package com.example.commitguard.service;

import com.example.commitguard.config.AppProperties;
import com.example.commitguard.exception.GitCommandException;
import com.example.commitguard.exception.InvalidRepositoryException;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Wrapper around the local {@code git} binary, executed via {@link ProcessBuilder}.
 *
 * <p>Security notes:
 * <ul>
 *   <li>All git arguments are passed as a <em>list</em>, never through a shell command string,
 *       preventing command injection regardless of commit message content.</li>
 *   <li>The working directory is set to the repository root when it can be determined,
 *       so that git commands are not sensitive to the JVM's startup directory.</li>
 * </ul>
 */
@Service
public class GitService {

    private final AppProperties appProperties;

    public GitService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Returns {@code true} when the JVM is running inside a valid git work-tree.
     * Never throws; returns {@code false} on any error (git not installed, not a repo, etc.).
     */
    public boolean isInsideGitRepository() {
        try {
            String result = executeGitCommand(null, "rev-parse", "--is-inside-work-tree");
            return "true".equals(result.trim());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Returns the absolute path to the repository root.
     * Throws {@link InvalidRepositoryException} if not inside a git repo.
     */
    public String getRepoRoot() {
        ensureInsideRepo();
        return executeGitCommand(null, "rev-parse", "--show-toplevel").trim();
    }

    /**
     * Returns the output of {@code git diff --cached} (staged changes).
     * Returns an empty string when there are no staged changes.
     */
    public String getStagedDiff() {
        ensureInsideRepo();
        String root = safeGetRepoRoot();
        return executeGitCommand(root, "diff", "--cached");
    }

    /**
     * Returns the diff for a specific commit via {@code git show}.
     */
    public String getCommitDiff(String commitHash) {
        ensureInsideRepo();
        if (commitHash == null || commitHash.trim().isEmpty()) {
            throw new GitCommandException("Commit hash must not be empty.");
        }
        String root = safeGetRepoRoot();
        return executeGitCommand(root, "show", "--format=", "--no-ext-diff", commitHash.trim());
    }

    /**
     * Runs {@code git commit -m <message>} and returns stdout.
     * The message is passed as a separate argument to prevent any shell injection.
     */
    public String commit(String message) {
        ensureInsideRepo();
        if (message == null || message.trim().isEmpty()) {
            throw new GitCommandException("Commit message must not be empty.");
        }
        String root = safeGetRepoRoot();
        return executeGitCommand(root, "commit", "-m", message);
    }

    /**
     * Returns the current branch name (or {@code HEAD} when detached).
     */
    public String getCurrentBranch() {
        ensureInsideRepo();
        String root = safeGetRepoRoot();
        return executeGitCommand(root, "rev-parse", "--abbrev-ref", "HEAD").trim();
    }

    // -----------------------------------------------------------------------
    // Private helpers
    // -----------------------------------------------------------------------

    private void ensureInsideRepo() {
        if (!isInsideGitRepository()) {
            throw new InvalidRepositoryException(
                    "Not inside a Git repository. Navigate to a git-managed project directory.");
        }
    }

    /**
     * Resolves the repo root without throwing (used internally to set the working dir).
     * Returns {@code null} if the root cannot be determined; {@link ProcessBuilder} will
     * then inherit the JVM working directory.
     */
    private String safeGetRepoRoot() {
        try {
            return executeGitCommand(null, "rev-parse", "--show-toplevel").trim();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Executes a git command and returns its stdout output.
     *
     * @param workingDirectory the directory in which git runs, or {@code null} to inherit JVM cwd
     * @param args             git sub-command and arguments
     */
    private String executeGitCommand(String workingDirectory, String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        for (String arg : args) {
            command.add(arg);
        }

        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.environment().put("LANG", "en_US.UTF-8");

            if (workingDirectory != null) {
                File dir = new File(workingDirectory);
                if (dir.isDirectory()) {
                    builder.directory(dir);
                }
            }

            Process process = builder.start();

            // Start threads to drain process stdout and stderr concurrently to prevent deadlock
            StreamGobbler outputGobbler = new StreamGobbler(process.getInputStream());
            StreamGobbler errorGobbler = new StreamGobbler(process.getErrorStream());
            outputGobbler.start();
            errorGobbler.start();

            int timeout = appProperties.getGit().getTimeoutSeconds();
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                throw new GitCommandException(
                        "Git command timed out after " + timeout + "s: git " + String.join(" ", args));
            }

            // Wait for threads to finish reading remaining stream data
            outputGobbler.join();
            errorGobbler.join();

            String output = outputGobbler.getResult();
            String errorOutput = errorGobbler.getResult();

            int exitCode = process.exitValue();
            if (exitCode != 0) {
                String detail = (errorOutput != null && !errorOutput.isEmpty())
                        ? errorOutput
                        : ("exit code " + exitCode);
                throw new GitCommandException(
                        "Git command failed: git " + String.join(" ", args) + "\n" + detail);
            }

            return output;

        } catch (GitCommandException e) {
            throw e;
        } catch (Exception e) {
            throw new GitCommandException(
                    "Failed to execute git command: git " + String.join(" ", args), e);
        }
    }

    /**
     * Helper thread to concurrently read and buffer a process stream to avoid deadlock.
     */
    private static class StreamGobbler extends Thread {
        private final java.io.InputStream is;
        private final StringBuilder result = new StringBuilder();

        public StreamGobbler(java.io.InputStream is) {
            this.is = is;
        }

        @Override
        public void run() {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
                String line;
                boolean first = true;
                while ((line = br.readLine()) != null) {
                    if (!first) {
                        result.append("\n");
                    }
                    result.append(line);
                    first = false;
                }
            } catch (IOException e) {
                // Keep whatever we managed to read
            }
        }

        public String getResult() {
            return result.toString();
        }
    }
}
