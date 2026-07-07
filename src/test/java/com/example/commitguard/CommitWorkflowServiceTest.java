package com.example.commitguard;

import com.example.commitguard.model.*;
import com.example.commitguard.service.*;
import com.example.commitguard.ui.TerminalUiHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommitWorkflowServiceTest {

    @Mock
    private GitService gitService;
    @Mock
    private DiffParserService diffParserService;
    @Mock
    private SecretScannerService secretScannerService;
    @Mock
    private LlmService llmService;
    @Mock
    private ConfigService configService;
    @Mock
    private TerminalUiHelper uiHelper;

    private CommitWorkflowService workflowService;

    @BeforeEach
    void setUp() {
        workflowService = new CommitWorkflowService(
                gitService,
                diffParserService,
                secretScannerService,
                llmService,
                configService,
                uiHelper
        );
    }

    @Test
    @DisplayName("runCommitWorkflow aborts if not in git repo")
    void testCommitWorkflowNotInRepo() {
        when(gitService.isInsideGitRepository()).thenReturn(false);

        workflowService.runCommitWorkflow();

        verify(uiHelper).printError(contains("Not inside a Git repository"));
        verifyNoInteractions(diffParserService, secretScannerService, llmService);
    }

    @Test
    @DisplayName("runCommitWorkflow aborts if diff is empty")
    void testCommitWorkflowEmptyDiff() {
        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(new AppConfig());
        when(gitService.getStagedDiff()).thenReturn("");

        workflowService.runCommitWorkflow();

        verify(uiHelper).printWarning(contains("No staged changes found"));
        verifyNoInteractions(diffParserService, secretScannerService, llmService);
    }

    @Test
    @DisplayName("runCommitWorkflow scans, redacts and commits selected option")
    void testCommitWorkflowSuccess() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        
        List<SecretFinding> findings = new ArrayList<>();
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);

        List<CommitMessageCandidate> candidates = List.of(
                CommitMessageCandidate.builder().optionNumber(1).message("feat: test").reason("reason").build(),
                CommitMessageCandidate.builder().optionNumber(2).message("chore: test2").reason("reason2").build(),
                CommitMessageCandidate.builder().optionNumber(3).message("fix: test3").reason("reason3").build()
        );

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);
        when(llmService.generateCommitMessages(redactedSummary, config)).thenReturn(candidates);
        when(uiHelper.promptInput(anyString(), anyString())).thenReturn("1");
        when(gitService.commit("feat: test")).thenReturn("success hash");

        workflowService.runCommitWorkflow();

        // Verify the SECURITY INVARIANT: scanAndRedact called with rawSummary, generateCommitMessages called with REDACTED summary
        verify(secretScannerService).scanAndRedact(same(rawSummary));
        verify(llmService).generateCommitMessages(same(redactedSummary), same(config));
        verify(llmService, never()).generateCommitMessages(same(rawSummary), any());

        verify(gitService).commit("feat: test");
        verify(uiHelper).printSuccess("Commit successful!");
    }

    @Test
    @DisplayName("runCommitWorkflow warns on critical secrets and aborts if user rejects confirmation")
    void testCommitWorkflowCriticalSecretAborted() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        
        List<SecretFinding> findings = List.of(
                SecretFinding.builder().severity(Severity.CRITICAL).type("GitHub Access Token").build()
        );
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);
        when(secretScannerService.hasHighSeverityFindings(findings)).thenReturn(true);
        when(uiHelper.promptConfirmation(anyString(), eq(false))).thenReturn(false);

        workflowService.runCommitWorkflow();

        verify(uiHelper).printError(contains("CRITICAL LEAK: GitHub Access Token"));
        verify(uiHelper).printInfo(contains("Commit aborted by user"));
        verifyNoInteractions(llmService);
        verify(gitService, never()).commit(anyString());
    }

    @Test
    @DisplayName("runCommitWorkflow with dryRun skips git commit execution")
    void testCommitWorkflowDryRun() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        List<SecretFinding> findings = new ArrayList<>();
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);

        List<CommitMessageCandidate> candidates = List.of(
                CommitMessageCandidate.builder().optionNumber(1).message("feat: test").reason("reason").build(),
                CommitMessageCandidate.builder().optionNumber(2).message("chore: fallback").reason("reason2").build(),
                CommitMessageCandidate.builder().optionNumber(3).message("fix: test3").reason("reason3").build()
        );

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);
        when(llmService.generateCommitMessages(redactedSummary, config)).thenReturn(candidates);
        when(uiHelper.promptInput(anyString(), anyString())).thenReturn("1");

        workflowService.runCommitWorkflow(true, false); // dryRun = true

        verify(gitService, never()).commit(anyString());
        verify(uiHelper).printWarning(contains("Dry-run mode active"));
        verify(uiHelper).printInfo(contains("Would execute: git commit"));
    }

    @Test
    @DisplayName("runCommitWorkflow with noAi bypasses LLM and uses local fallbacks")
    void testCommitWorkflowNoAi() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        List<SecretFinding> findings = new ArrayList<>();
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);

        List<CommitMessageCandidate> fallbacks = List.of(
                CommitMessageCandidate.builder().optionNumber(1).message("chore: fallback").reason("reason").build(),
                CommitMessageCandidate.builder().optionNumber(2).message("chore: fallback 2").reason("reason2").build(),
                CommitMessageCandidate.builder().optionNumber(3).message("chore: fallback 3").reason("reason3").build()
        );

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);
        when(llmService.generateLocalFallbackCommitMessages(redactedSummary)).thenReturn(fallbacks);
        when(uiHelper.promptInput(anyString(), anyString())).thenReturn("1");
        when(gitService.commit("chore: fallback")).thenReturn("success");

        workflowService.runCommitWorkflow(false, true); // noAi = true

        verify(llmService, never()).generateCommitMessages(any(), any());
        verify(llmService).generateLocalFallbackCommitMessages(same(redactedSummary));
        verify(gitService).commit("chore: fallback");
    }

    @Test
    @DisplayName("runReviewWorkflow reviews staged diff and calls llm with redacted summary")
    void testReviewWorkflowStaged() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).includedFileCount(1).empty(false).build();
        
        List<SecretFinding> findings = new ArrayList<>();
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).includedFileCount(1).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);
        ReviewReport report = ReviewReport.builder().build();

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);
        when(llmService.reviewDiff(redactedSummary, findings, config)).thenReturn(report);

        workflowService.runReviewWorkflow(null);

        verify(secretScannerService).scanAndRedact(same(rawSummary));
        verify(llmService).reviewDiff(same(redactedSummary), same(findings), same(config));
        verify(uiHelper).renderReviewReport(same(report));
    }

    @Test
    @DisplayName("runReviewWorkflow with noAi bypasses Ollama call and creates local static report")
    void testReviewWorkflowNoAi() {
        AppConfig config = new AppConfig();
        String rawDiff = "diff --git a/file b/file";
        DiffSummary rawSummary = DiffSummary.builder().files(new ArrayList<>()).includedFileCount(1).empty(false).build();
        
        List<SecretFinding> findings = new ArrayList<>();
        DiffSummary redactedSummary = DiffSummary.builder().files(new ArrayList<>()).includedFileCount(1).empty(false).build();
        SecretScanResult scanResult = new SecretScanResult(findings, redactedSummary);

        when(gitService.isInsideGitRepository()).thenReturn(true);
        when(configService.load()).thenReturn(config);
        when(gitService.getStagedDiff()).thenReturn(rawDiff);
        when(diffParserService.parse(rawDiff, config)).thenReturn(rawSummary);
        when(secretScannerService.scanAndRedact(rawSummary)).thenReturn(scanResult);

        workflowService.runReviewWorkflow(null, true); // noAi = true

        verify(secretScannerService).scanAndRedact(same(rawSummary));
        verifyNoInteractions(llmService);
        verify(uiHelper).renderReviewReport(any(ReviewReport.class));
    }
}
