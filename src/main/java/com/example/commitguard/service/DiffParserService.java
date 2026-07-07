package com.example.commitguard.service;

import com.example.commitguard.config.AppProperties;
import com.example.commitguard.model.AppConfig;
import com.example.commitguard.model.DiffSummary;
import com.example.commitguard.model.FileDiff;
import org.springframework.stereotype.Service;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses unified git diff output into a structured {@link DiffSummary}.
 *
 * <p>Correctly handles:
 * <ul>
 *   <li>Normal paths: {@code --- a/src/Foo.java} / {@code +++ b/src/Foo.java}</li>
 *   <li>Git-quoted paths with spaces: {@code --- "a/My File.java"}</li>
 *   <li>New files: {@code --- /dev/null}</li>
 *   <li>Deleted files: {@code +++ /dev/null}</li>
 *   <li>Renamed files: {@code rename from ...} / {@code rename to ...}</li>
 *   <li>Renamed + modified files (preserves RENAME, does not downgrade to ADD)</li>
 *   <li>Binary files</li>
 *   <li>Ignore globs (lock files, build/target/dist folders, etc.)</li>
 * </ul>
 */
@Service
public class DiffParserService {

    private static final String DEV_NULL = "/dev/null";

    private final AppProperties appProperties;

    public DiffParserService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    public DiffSummary parse(String rawDiff, AppConfig config) {
        if (rawDiff == null || rawDiff.trim().isEmpty()) {
            return DiffSummary.builder()
                    .files(new ArrayList<>())
                    .totalAddedLines(0)
                    .totalRemovedLines(0)
                    .includedFileCount(0)
                    .ignoredFileCount(0)
                    .empty(true)
                    .build();
        }

        List<FileDiff> fileDiffs = new ArrayList<>();
        int totalAdded = 0;
        int totalRemoved = 0;
        int includedCount = 0;
        int ignoredCount = 0;

        // Split on the start of each "diff --git" block (look-ahead keeps the delimiter)
        String[] parts = rawDiff.split("(?=diff --git )");

        for (String part : parts) {
            if (part.trim().isEmpty()) continue;

            FileDiff fileDiff = parseSingleFileDiff(part);
            if (fileDiff.getFilePath() == null) continue;

            boolean ignored = isIgnored(fileDiff.getFilePath(), config.getIgnoreFiles());
            fileDiff.setIgnored(ignored);

            if (ignored) {
                ignoredCount++;
            } else {
                includedCount++;
                if (!fileDiff.isBinary()) {
                    totalAdded += fileDiff.getAddedLines();
                    totalRemoved += fileDiff.getRemovedLines();
                }
            }

            fileDiffs.add(fileDiff);
        }

        return DiffSummary.builder()
                .files(fileDiffs)
                .totalAddedLines(totalAdded)
                .totalRemovedLines(totalRemoved)
                .includedFileCount(includedCount)
                .ignoredFileCount(ignoredCount)
                .empty(includedCount == 0)
                .build();
    }

    /**
     * Converts a {@link DiffSummary} to a compact text representation suitable
     * for inclusion in an LLM prompt.  Non-text and ignored files are skipped.
     * The result is truncated to {@code commitguard.diff.max-chars} if needed.
     */
    public String toCleanDiffText(DiffSummary summary) {
        if (summary == null || summary.isEmpty()) return "No changes.";

        StringBuilder sb = new StringBuilder();
        for (FileDiff file : summary.getFiles()) {
            if (file.isIgnored() || file.isBinary()) continue;
            sb.append("File: ").append(file.getFilePath()).append("\n");
            sb.append("Change Type: ").append(file.getChangeType()).append("\n");
            sb.append("Patch:\n").append(file.getRawPatch()).append("\n\n");
        }

        int maxChars = appProperties.getDiff().getMaxChars();
        if (sb.length() > maxChars) {
            return sb.substring(0, maxChars) + "\n\n... [DIFF TRUNCATED DUE TO SIZE LIMIT] ...";
        }
        return sb.toString();
    }

    // -----------------------------------------------------------------------
    // Private parsing helpers
    // -----------------------------------------------------------------------

    private FileDiff parseSingleFileDiff(String rawFileDiff) {
        String[] lines = rawFileDiff.split("\n");

        String filePath = null;
        // Default to MODIFY; will be overridden as the headers are parsed
        String changeType = "MODIFY";
        boolean binary = false;
        int added = 0;
        int removed = 0;
        StringBuilder rawPatch = new StringBuilder();
        boolean patchStarted = false;
        boolean alreadyRenamed = false; // Guard: don't demote RENAME → ADD

        for (String line : lines) {

            // --- diff header lines ---
            if (line.startsWith("--- ")) {
                String path = extractPath(line.substring(4).trim());
                if (!DEV_NULL.equals(path) && filePath == null) {
                    filePath = path;
                    changeType = "DELETE"; // tentative: assume delete until we see +++
                }

            } else if (line.startsWith("+++ ")) {
                String path = extractPath(line.substring(4).trim());
                if (DEV_NULL.equals(path)) {
                    // The file was deleted
                    changeType = "DELETE";
                } else {
                    filePath = path; // always take the b/ path as canonical
                    if (!alreadyRenamed) {
                        // Determine ADD vs MODIFY based on whether --- pointed to /dev/null
                        if ("DELETE".equals(changeType)) {
                            // The --- line was a real file path, so this is MODIFY
                            changeType = "MODIFY";
                        } else {
                            // --- was /dev/null (or not yet seen): this is a new file
                            changeType = "ADD";
                        }
                    }
                    // If alreadyRenamed is true, keep changeType == "RENAME"
                }

            } else if (line.startsWith("rename from ")) {
                changeType = "RENAME";
                alreadyRenamed = true;
                // Keep existing filePath if already set

            } else if (line.startsWith("rename to ")) {
                filePath = line.substring("rename to ".length()).trim();
                changeType = "RENAME";
                alreadyRenamed = true;

            } else if (line.contains("Binary files") ||
                    line.contains("GIT binary patch") ||
                    line.startsWith("Binary file")) {
                binary = true;
            }

            // Hunk header marks start of patch content
            if (line.startsWith("@@ ")) {
                patchStarted = true;
            }

            if (patchStarted) {
                rawPatch.append(line).append("\n");
            }

            // Count added/removed lines (exclude file-header markers +++ and ---)
            if (!line.startsWith("+++ ") && !line.startsWith("--- ")) {
                if (line.startsWith("+")) {
                    added++;
                } else if (line.startsWith("-")) {
                    removed++;
                }
            }
        }

        // Fallback: if headers were missing, extract path from "diff --git a/... b/..." line
        if (filePath == null && lines.length > 0 && lines[0].startsWith("diff --git ")) {
            filePath = extractPathFromDiffGitHeader(lines[0]);
        }

        return FileDiff.builder()
                .filePath(filePath)
                .changeType(changeType)
                .rawPatch(rawPatch.toString())
                .addedLines(added)
                .removedLines(removed)
                .binary(binary)
                .ignored(false)
                .build();
    }

    /**
     * Extracts a file path from a diff prefix line segment.
     *
     * <p>Git emits paths in two forms:
     * <ul>
     *   <li>Plain: {@code a/src/main/App.java} or {@code /dev/null}</li>
     *   <li>Quoted (for paths with spaces/special chars):
     *       {@code "a/src/main/My App.java"}</li>
     * </ul>
     *
     * @param raw the text after stripping the leading {@code --- } / {@code +++ } prefix
     * @return the canonical relative path, or {@code /dev/null}, or the raw value if unknown
     */
    private String extractPath(String raw) {
        if (raw == null || raw.isEmpty()) return raw;

        // Strip surrounding double-quotes (Git uses them for special characters / spaces)
        if (raw.startsWith("\"") && raw.endsWith("\"")) {
            raw = raw.substring(1, raw.length() - 1);
        }

        if (DEV_NULL.equals(raw)) return DEV_NULL;

        // Strip the "a/" or "b/" prefix that Git adds
        if (raw.startsWith("a/") || raw.startsWith("b/")) {
            return raw.substring(2);
        }

        return raw;
    }

    /**
     * Last-resort path extraction from the {@code diff --git a/... b/...} header line.
     */
    private String extractPathFromDiffGitHeader(String line) {
        int idxB = line.indexOf(" b/");
        if (idxB == -1) return null;
        String path = line.substring(idxB + 3).trim();
        // Strip surrounding quotes if present
        if (path.startsWith("\"") && path.endsWith("\"")) {
            path = path.substring(1, path.length() - 1);
        }
        return path;
    }

    // -----------------------------------------------------------------------
    // Ignore-pattern matching
    // -----------------------------------------------------------------------

    private boolean isIgnored(String filePath, List<String> ignorePatterns) {
        if (ignorePatterns == null || ignorePatterns.isEmpty()) return false;

        String normalizedPath = filePath.replace("\\", "/");

        for (String pattern : ignorePatterns) {
            String normalizedPattern = pattern.replace("\\", "/");

            // Handle "folder/**" patterns
            if (normalizedPattern.endsWith("/**")) {
                String folder = normalizedPattern.substring(0, normalizedPattern.length() - 3);
                if (normalizedPath.startsWith(folder + "/") ||
                        normalizedPath.contains("/" + folder + "/") ||
                        normalizedPath.equals(folder)) {
                    return true;
                }
                continue; // handled above; do not fall through to PathMatcher
            }

            // Exact match
            if (normalizedPath.equals(normalizedPattern)) return true;

            // Suffix match (e.g., pattern = "package-lock.json")
            if (normalizedPath.endsWith("/" + normalizedPattern)) return true;

            // Glob matching via Java NIO PathMatcher
            try {
                String globPattern = normalizedPattern;
                // If pattern has no path separator and no leading **, make it match anywhere
                if (!globPattern.contains("/") && !globPattern.startsWith("**")) {
                    globPattern = "**/" + globPattern;
                }
                PathMatcher matcher = FileSystems.getDefault()
                        .getPathMatcher("glob:" + globPattern);
                Path path = Paths.get(normalizedPath);
                if (matcher.matches(path)) return true;
            } catch (Exception ignored) {
                // Malformed glob — skip this pattern
            }
        }

        return false;
    }
}
