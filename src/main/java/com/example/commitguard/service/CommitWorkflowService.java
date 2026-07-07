package com.example.commitguard.service;

import com.example.commitguard.model.*;
import com.example.commitguard.ui.TerminalUiHelper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Orchestrates the two main workflows:
 * <ul>
 *   <li>{@link #runCommitWorkflow()} – scan, redact, AI commit message, git commit</li>
 *   <li>{@link #runReviewWorkflow(String)} – scan, redact, AI code review</li>
 * </ul>
 *
 * <p><strong>Security invariant:</strong> the raw {@link DiffSummary} is scanned and redacted
 * <em>before</em> it is ever passed to {@link LlmService}. Only
 * {@link SecretScanResult#redactedSummary()} reaches the LLM prompt.
 */
@Service
public class CommitWorkflowService {

    private final GitService gitService;
    private final DiffParserService diffParserService;
    private final SecretScannerService secretScannerService;
    private final LlmService llmService;
    private final ConfigService configService;
    private final TerminalUiHelper uiHelper;

    public CommitWorkflowService(GitService gitService,
                                 DiffParserService diffParserService,
                                 SecretScannerService secretScannerService,
                                 LlmService llmService,
                                 ConfigService configService,
                                 TerminalUiHelper uiHelper) {
        this.gitService = gitService;
        this.diffParserService = diffParserService;
        this.secretScannerService = secretScannerService;
        this.llmService = llmService;
        this.configService = configService;
        this.uiHelper = uiHelper;
    }

    // -----------------------------------------------------------------------
    // Commit workflow
    // -----------------------------------------------------------------------

    public void runCommitWorkflow() {
        runCommitWorkflow(false, false);
    }

    public void runCommitWorkflow(boolean dryRun, boolean noAi) {
        uiHelper.printHeader("COMMITGUARD COMMIT ASSISTANT");

        if (!gitService.isInsideGitRepository()) {
            uiHelper.printError("Not inside a Git repository. Please navigate to a Git repository.");
            return;
        }

        AppConfig config = configService.load();
        String rawDiff;
        try {
            rawDiff = gitService.getStagedDiff();
        } catch (Exception e) {
            uiHelper.printError("Failed to read staged changes: " + e.getMessage());
            return;
        }

        if (rawDiff == null || rawDiff.trim().isEmpty()) {
            uiHelper.printWarning("No staged changes found. Run 'git add <files>' first before committing.");
            return;
        }

        DiffSummary summary = diffParserService.parse(rawDiff, config);
        if (summary.isEmpty()) {
            uiHelper.printWarning("All staged changes are ignored based on configuration rules.");
            return;
        }

        // --- Security: scan and redact BEFORE sending anything to the LLM ---
        uiHelper.printInfo("Running local security credentials scan...");
        SecretScanResult scanResult = secretScannerService.scanAndRedact(summary);
        List<SecretFinding> secretFindings = scanResult.findings();
        DiffSummary redactedSummary = scanResult.redactedSummary();

        if (!secretFindings.isEmpty()) {
            uiHelper.printWarning("Security scan found " + secretFindings.size() + " potential secret leak(s).");
            for (SecretFinding finding : secretFindings) {
                if (finding.getSeverity() == Severity.HIGH || finding.getSeverity() == Severity.CRITICAL) {
                    uiHelper.printError("CRITICAL LEAK: " + finding.getType()
                            + " in " + finding.getFilePath() + ":" + finding.getLineNumber());
                    uiHelper.printInfo("  Masked Value: " + finding.getMaskedValue());
                } else {
                    uiHelper.printWarning("Potential Leak: " + finding.getType()
                            + " in " + finding.getFilePath() + ":" + finding.getLineNumber());
                }
            }

            if (secretScannerService.hasHighSeverityFindings(secretFindings)) {
                uiHelper.printError("High/Critical severity secrets detected! The secret values have been "
                        + "redacted in the LLM prompt for your safety.");
                boolean forceContinue = uiHelper.promptConfirmation(
                        "Are you sure you want to proceed? (Commit will use redacted diff)", false);
                if (!forceContinue) {
                    uiHelper.printInfo("Commit aborted by user. Fix the secret leaks before committing.");
                    return;
                }
            }
        }

        List<CommitMessageCandidate> candidates;
        if (noAi) {
            uiHelper.printInfo("AI processing disabled. Generating local fallback commit messages...");
            candidates = llmService.generateLocalFallbackCommitMessages(redactedSummary);
        } else {
            // Use the REDACTED summary for all LLM calls
            uiHelper.printInfo("Analyzing changes and generating commit message candidates via Ollama...");
            candidates = llmService.generateCommitMessages(redactedSummary, config);
        }

        uiHelper.printHeader("SELECT A COMMIT MESSAGE");
        for (CommitMessageCandidate c : candidates) {
            uiHelper.printInfo(c.getOptionNumber() + ". " + c.getMessage());
            uiHelper.printInfo("   Reason: " + c.getReason());
            uiHelper.printInfo("");
        }
        uiHelper.printInfo("e. Edit commit message manually");
        uiHelper.printInfo("q. Quit and abort commit");
        uiHelper.printInfo("");

        String selection = uiHelper.promptInput("Select option", "q");
        String finalMessage = null;

        if ("1".equals(selection) || "2".equals(selection) || "3".equals(selection)) {
            int opt = Integer.parseInt(selection);
            finalMessage = candidates.get(opt - 1).getMessage();
        } else if ("e".equalsIgnoreCase(selection)) {
            finalMessage = uiHelper.promptInput("Enter custom commit message", "");
            if (finalMessage == null || finalMessage.trim().isEmpty()) {
                uiHelper.printError("Commit message cannot be empty. Commit aborted.");
                return;
            }
            finalMessage = finalMessage.trim();
        } else {
            uiHelper.printInfo("Commit aborted.");
            return;
        }

        if (dryRun) {
            uiHelper.printWarning("Dry-run mode active. Git commit execution skipped.");
            uiHelper.printInfo("Would execute: git commit -m \"" + finalMessage + "\"");
            return;
        }

        try {
            uiHelper.printInfo("Executing git commit...");
            String result = gitService.commit(finalMessage);
            uiHelper.printSuccess("Commit successful!");
            if (result != null && !result.isEmpty()) {
                uiHelper.printInfo(result);
            }
        } catch (Exception e) {
            uiHelper.printError("Git commit execution failed: " + e.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // Review workflow
    // -----------------------------------------------------------------------

    public void runReviewWorkflow(String commitHash) {
        runReviewWorkflow(commitHash, false);
    }

    public void runReviewWorkflow(String commitHash, boolean noAi) {
        uiHelper.printHeader("COMMITGUARD CODE REVIEW");

        if (!gitService.isInsideGitRepository()) {
            uiHelper.printError("Not inside a Git repository. Please navigate to a Git repository.");
            return;
        }

        AppConfig config = configService.load();
        boolean isStaged = (commitHash == null || commitHash.trim().isEmpty());
        String rawDiff;

        try {
            if (isStaged) {
                uiHelper.printInfo("Analyzing staged changes...");
                rawDiff = gitService.getStagedDiff();
            } else {
                uiHelper.printInfo("Analyzing commit " + commitHash + "...");
                rawDiff = gitService.getCommitDiff(commitHash);
            }
        } catch (Exception e) {
            uiHelper.printError("Failed to read Git diff: " + e.getMessage());
            return;
        }

        if (rawDiff == null || rawDiff.trim().isEmpty()) {
            if (isStaged) {
                uiHelper.printWarning(
                        "No staged changes found. Run 'git add <files>' first or specify a commit hash with '--commit <hash>'.");
            } else {
                uiHelper.printWarning("No changes found in commit " + commitHash);
            }
            return;
        }

        DiffSummary summary = diffParserService.parse(rawDiff, config);
        if (summary.isEmpty()) {
            uiHelper.printWarning("No changes to review. All modified files are skipped by ignore rules.");
            return;
        }

        uiHelper.printInfo("Files modified: " + summary.getIncludedFileCount()
                + " (ignored: " + summary.getIgnoredFileCount() + ")");

        // --- Security: scan and redact BEFORE sending anything to the LLM ---
        uiHelper.printInfo("Running local security credentials scan...");
        SecretScanResult scanResult = secretScannerService.scanAndRedact(summary);
        List<SecretFinding> secretFindings = scanResult.findings();
        DiffSummary redactedSummary = scanResult.redactedSummary();

        ReviewReport report;
        if (noAi) {
            uiHelper.printInfo("AI processing disabled. Showing local scan results only.");
            report = ReviewReport.builder()
                    .secretFindings(secretFindings)
                    .vulnerabilities(new java.util.ArrayList<>())
                    .codeSmells(new java.util.ArrayList<>())
                    .suggestions(new java.util.ArrayList<>())
                    .summary("Static analysis complete. AI code review was skipped via --no-ai flag.")
                    .build();
        } else {
            uiHelper.printInfo("Requesting local AI review via Ollama (" + config.getModel() + ")...");
            // Pass ONLY the redacted diff to the LLM
            report = llmService.reviewDiff(redactedSummary, secretFindings, config);
        }

        uiHelper.renderReviewReport(report);
    }
}
