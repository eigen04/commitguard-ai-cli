package com.example.commitguard.service;

import com.example.commitguard.config.AppProperties;
import com.example.commitguard.exception.LlmException;
import com.example.commitguard.model.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Thin facade over Spring AI's Ollama integration.
 *
 * <p>Design principles:
 * <ul>
 *   <li>The Ollama client is constructed on demand (not at startup) so the application
 *       boots regardless of whether Ollama is running.</li>
 *   <li>Only <em>redacted</em> diff text should be passed to this service. Enforcement
 *       is the responsibility of {@link CommitWorkflowService}.</li>
 *   <li>Prompt templates include guardrails against prompt injection and secret exposure.</li>
 *   <li>JSON parsing is retried once; on double failure a safe fallback is returned.</li>
 *   <li>If Ollama is unreachable, both methods return deterministic local fallbacks
 *       rather than crashing.</li>
 * </ul>
 */
@Slf4j
@Service
public class LlmService {

    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final DiffParserService diffParserService;

    @Value("classpath:prompts/commit-message-prompt.st")
    private Resource commitMessagePromptResource;

    @Value("classpath:prompts/review-prompt.st")
    private Resource reviewPromptResource;

    public LlmService(AppProperties appProperties,
                      ObjectMapper objectMapper,
                      DiffParserService diffParserService) {
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
        this.diffParserService = diffParserService;
    }

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Generates exactly 3 Conventional Commit message candidates.
     *
     * <p>The {@code diffSummary} MUST be the <em>redacted</em> summary from
     * {@link SecretScannerService#scanAndRedact(DiffSummary)}.
     */
    public List<CommitMessageCandidate> generateCommitMessages(DiffSummary diffSummary, AppConfig config) {
        String cleanDiff = diffParserService.toCleanDiffText(diffSummary);

        try {
            OllamaChatModel chatModel = buildChatModel(config);
            PromptTemplate promptTemplate = new PromptTemplate(commitMessagePromptResource);
            Prompt prompt = promptTemplate.create(Map.of(
                    "diff", cleanDiff,
                    "conventionalCommits", String.valueOf(config.isConventionalCommits())
            ));

            String retryInstruction =
                    "You MUST return ONLY a raw JSON object with a 'messages' array. "
                    + "Absolutely no markdown, code fences, explanatory text, or comments.";

            CommitMessageWrapper wrapper = callAndParse(chatModel, prompt, CommitMessageWrapper.class, retryInstruction);
            return buildCandidates(wrapper);

        } catch (Exception e) {
            log.warn("Ollama unavailable or returned invalid JSON. Falling back to local templates. Reason: {}", e.getMessage());
            return generateLocalFallbackCommitMessages(diffSummary);
        }
    }

    /**
     * Reviews a diff and returns a structured {@link ReviewReport}.
     *
     * <p>The {@code diffSummary} MUST be the <em>redacted</em> summary.
     * The {@code secretFindings} list is attached to the report for UI display;
     * raw secret values are masked and were never sent to Ollama.
     */
    public ReviewReport reviewDiff(DiffSummary diffSummary,
                                   List<SecretFinding> secretFindings,
                                   AppConfig config) {
        String cleanDiff = diffParserService.toCleanDiffText(diffSummary);

        String secretFindingsText = secretFindings.isEmpty()
                ? "None."
                : secretFindings.stream()
                        .map(f -> "- Type: " + f.getType() + ", File: " + f.getFilePath() + ":" + f.getLineNumber())
                        .collect(java.util.stream.Collectors.joining("\n"));

        try {
            OllamaChatModel chatModel = buildChatModel(config);
            PromptTemplate promptTemplate = new PromptTemplate(reviewPromptResource);
            Prompt prompt = promptTemplate.create(Map.of(
                    "diff", cleanDiff,
                    "secretFindings", secretFindingsText
            ));

            String retryInstruction =
                    "Return ONLY valid JSON matching exactly: "
                    + "{\"summary\": \"...\", \"vulnerabilities\": [], \"codeSmells\": [], \"suggestions\": []}. "
                    + "No other text or wrappers.";

            LlmReviewReport reportJson = callAndParse(chatModel, prompt, LlmReviewReport.class, retryInstruction);

            return ReviewReport.builder()
                    .secretFindings(secretFindings)
                    .vulnerabilities(sanitizeFindings(
                            reportJson != null ? reportJson.vulnerabilities : null, Severity.HIGH))
                    .codeSmells(sanitizeFindings(
                            reportJson != null ? reportJson.codeSmells : null, Severity.MEDIUM))
                    .suggestions(sanitizeFindings(
                            reportJson != null ? reportJson.suggestions : null, Severity.LOW))
                    .summary(reportJson != null && reportJson.summary != null
                            ? reportJson.summary
                            : "AI review completed.")
                    .build();

        } catch (Exception e) {
            log.warn("Ollama code review failed. Showing local scan results only. Reason: {}", e.getMessage());
            return ReviewReport.builder()
                    .secretFindings(secretFindings)
                    .vulnerabilities(new ArrayList<>())
                    .codeSmells(new ArrayList<>())
                    .suggestions(new ArrayList<>())
                    .summary("Local static review completed. AI code review was skipped because Ollama "
                            + "is unreachable at " + config.getOllamaUrl())
                    .build();
        }
    }

    // -----------------------------------------------------------------------
    // Ollama client construction
    // -----------------------------------------------------------------------

    /**
     * Builds an {@link OllamaChatModel} using the runtime configuration so that
     * the user's chosen model and URL take effect without an application restart.
     */
    private OllamaChatModel buildChatModel(AppConfig config) {
        OllamaApi ollamaApi = OllamaApi.builder()
                .baseUrl(config.getOllamaUrl())
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(ollamaApi)
                .defaultOptions(OllamaOptions.builder()
                        .model(config.getModel())
                        .temperature(0.2)
                        .build())
                .build();
    }

    // -----------------------------------------------------------------------
    // JSON call / parse with retry
    // -----------------------------------------------------------------------

    private <T> T callAndParse(OllamaChatModel chatModel,
                                Prompt prompt,
                                Class<T> clazz,
                                String retryInstruction) {
        String content = "";
        try {
            content = chatModel.call(prompt).getResult().getOutput().getText();
            return parseJson(content, clazz);
        } catch (Exception firstException) {
            if (!appProperties.getAi().isRetryOnJsonFailure()) {
                throw new LlmException("Ollama JSON parsing failed. Raw content:\n" + content, firstException);
            }
            // Retry with an explicit stricter instruction appended to the original prompt
            try {
                String retryText = prompt.getContents() + "\n\nCRITICAL: " + retryInstruction;
                Prompt retryPrompt = new Prompt(retryText);
                content = chatModel.call(retryPrompt).getResult().getOutput().getText();
                return parseJson(content, clazz);
            } catch (Exception retryException) {
                throw new LlmException("Ollama JSON parsing failed twice.\nLast raw content:\n" + content,
                        retryException);
            }
        }
    }

    /**
     * Strips optional Markdown code-fence wrapping before deserializing.
     * Models sometimes wrap JSON in {@code ```json ... ```} despite being told not to.
     */
    private <T> T parseJson(String content, Class<T> clazz) throws Exception {
        String json = content.trim();

        // Strip leading ```json or ``` fence
        if (json.startsWith("```")) {
            int firstNewline = json.indexOf("\n");
            json = (firstNewline != -1) ? json.substring(firstNewline + 1) : json.substring(3);
            if (json.endsWith("```")) {
                json = json.substring(0, json.length() - 3);
            }
            json = json.trim();
        }
        // Strip bare "json" word that some models prepend
        if (json.startsWith("json") && json.length() > 4 && Character.isWhitespace(json.charAt(4))) {
            json = json.substring(4).trim();
        }

        if (clazz == CommitMessageWrapper.class && json.startsWith("[")) {
            LlmCommitMessage[] array = objectMapper.readValue(json, LlmCommitMessage[].class);
            CommitMessageWrapper wrapper = new CommitMessageWrapper();
            wrapper.messages = java.util.Arrays.asList(array);
            return clazz.cast(wrapper);
        }

        return objectMapper.readValue(json, clazz);
    }

    // -----------------------------------------------------------------------
    // Local fallback generation
    // -----------------------------------------------------------------------

    private List<CommitMessageCandidate> buildCandidates(CommitMessageWrapper wrapper) {
        List<CommitMessageCandidate> candidates = new ArrayList<>();
        if (wrapper != null && wrapper.messages != null) {
            int opt = 1;
            for (LlmCommitMessage msg : wrapper.messages) {
                if (msg == null) continue;
                candidates.add(CommitMessageCandidate.builder()
                        .optionNumber(opt++)
                        .message(msg.message != null ? msg.message : "chore: update code")
                        .reason(msg.reason != null ? msg.reason : "AI-generated suggestion.")
                        .build());
                if (opt > 3) break;
            }
        }

        // Pad to exactly 3 candidates with deterministic fallbacks
        while (candidates.size() < 3) {
            int nextOpt = candidates.size() + 1;
            candidates.add(CommitMessageCandidate.builder()
                    .optionNumber(nextOpt)
                    .message("chore: update project files (option " + nextOpt + ")")
                    .reason("Auto-generated fallback due to incomplete AI response.")
                    .build());
        }
        return candidates;
    }

    public List<CommitMessageCandidate> generateLocalFallbackCommitMessages(DiffSummary diffSummary) {
        String mainChange = "minor updates";
        if (diffSummary != null && diffSummary.getFiles() != null && !diffSummary.getFiles().isEmpty()) {
            FileDiff first = diffSummary.getFiles().get(0);
            if (first.getFilePath() != null) {
                // Use the file name only, not the full path, for a cleaner message
                String fp = first.getFilePath();
                int slash = fp.lastIndexOf('/');
                mainChange = "update " + (slash >= 0 ? fp.substring(slash + 1) : fp);
            }
        }

        List<CommitMessageCandidate> candidates = new ArrayList<>();
        candidates.add(CommitMessageCandidate.builder()
                .optionNumber(1)
                .message("refactor: " + mainChange)
                .reason("Fallback: refactoring commit based on changed file.")
                .build());
        candidates.add(CommitMessageCandidate.builder()
                .optionNumber(2)
                .message("feat: " + mainChange)
                .reason("Fallback: feature commit based on changed file.")
                .build());
        candidates.add(CommitMessageCandidate.builder()
                .optionNumber(3)
                .message("chore: patch code changes")
                .reason("Generic fallback commit message.")
                .build());
        return candidates;
    }

    private List<ReviewFinding> sanitizeFindings(List<ReviewFinding> findings, Severity defaultSeverity) {
        if (findings == null) return new ArrayList<>();
        for (ReviewFinding f : findings) {
            if (f != null && f.getSeverity() == null) {
                f.setSeverity(defaultSeverity);
            }
        }
        return findings;
    }

    // -----------------------------------------------------------------------
    // Internal JSON mapping models (public for test access)
    // -----------------------------------------------------------------------

    public static class CommitMessageWrapper {
        public List<LlmCommitMessage> messages;
    }

    public static class LlmCommitMessage {
        public String message;
        public String reason;
    }

    public static class LlmReviewReport {
        public String summary;
        public List<ReviewFinding> vulnerabilities;
        public List<ReviewFinding> codeSmells;
        public List<ReviewFinding> suggestions;
    }
}
