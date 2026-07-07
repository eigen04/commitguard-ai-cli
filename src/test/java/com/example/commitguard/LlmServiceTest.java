package com.example.commitguard;

import com.example.commitguard.config.AppProperties;
import com.example.commitguard.model.*;
import com.example.commitguard.service.DiffParserService;
import com.example.commitguard.service.LlmService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link LlmService} that do NOT require Ollama to be running.
 *
 * <p>These tests exercise:
 * <ul>
 *   <li>JSON parsing of valid commit-message JSON</li>
 *   <li>JSON parsing with Markdown code-fence wrapping</li>
 *   <li>Fallback commit message generation when Ollama is unavailable</li>
 *   <li>Null / partial JSON fallback safety</li>
 * </ul>
 *
 * <p>Ollama integration is tested end-to-end only in a real environment.
 */
class LlmServiceTest {

    private LlmService llmService;
    private ObjectMapper objectMapper;
    private AppProperties appProperties;
    private DiffParserService diffParserService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        appProperties = new AppProperties();
        appProperties.getDiff().setMaxChars(20_000);
        diffParserService = new DiffParserService(appProperties);
        llmService = new LlmService(appProperties, objectMapper, diffParserService);
    }

    // -----------------------------------------------------------------------
    // JSON parse via reflection (private parseJson method)
    // -----------------------------------------------------------------------

    /**
     * Accesses the private {@code parseJson} method via reflection to test it directly
     * without needing a live Ollama server.
     */
    private <T> T invokeParseJson(String content, Class<T> clazz) throws Exception {
        Method method = LlmService.class.getDeclaredMethod("parseJson", String.class, Class.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        T result = (T) method.invoke(llmService, content, clazz);
        return result;
    }

    @Test
    @DisplayName("parseJson deserialises plain JSON CommitMessageWrapper")
    void testParseJsonPlainCommitMessages() throws Exception {
        String json = """
                {
                  "messages": [
                    {"message": "feat(api): add endpoint", "reason": "Added REST endpoint"},
                    {"message": "fix(db): fix connection leak", "reason": "Fixed pool exhaustion"},
                    {"message": "refactor(core): clean up utils", "reason": "Removed dead code"}
                  ]
                }
                """;

        LlmService.CommitMessageWrapper wrapper =
                invokeParseJson(json, LlmService.CommitMessageWrapper.class);

        assertNotNull(wrapper);
        assertNotNull(wrapper.messages);
        assertEquals(3, wrapper.messages.size());
        assertEquals("feat(api): add endpoint", wrapper.messages.get(0).message);
    }

    @Test
    @DisplayName("parseJson strips ```json code fence and deserialises correctly")
    void testParseJsonWithCodeFence() throws Exception {
        String json = """
                ```json
                {
                  "messages": [
                    {"message": "chore: update deps", "reason": "Updated dependencies"}
                  ]
                }
                ```
                """;

        LlmService.CommitMessageWrapper wrapper =
                invokeParseJson(json, LlmService.CommitMessageWrapper.class);

        assertNotNull(wrapper);
        assertNotNull(wrapper.messages);
        assertEquals(1, wrapper.messages.size());
        assertEquals("chore: update deps", wrapper.messages.get(0).message);
    }

    @Test
    @DisplayName("parseJson strips plain ``` code fence")
    void testParseJsonWithPlainCodeFence() throws Exception {
        String json = """
                ```
                {"messages": [{"message": "docs: update readme", "reason": "readme update"}]}
                ```
                """;

        LlmService.CommitMessageWrapper wrapper =
                invokeParseJson(json, LlmService.CommitMessageWrapper.class);

        assertNotNull(wrapper);
        assertEquals("docs: update readme", wrapper.messages.get(0).message);
    }

    @Test
    @DisplayName("parseJson supports raw JSON arrays for commit messages")
    void testParseJsonRawArrayCommitMessages() throws Exception {
        String json = """
                [
                  {"message": "feat(core): add generic arrays support", "reason": "more robust parsing"},
                  {"message": "chore: cleanup logging", "reason": "moved logs to temp folder"}
                ]
                """;

        LlmService.CommitMessageWrapper wrapper =
                invokeParseJson(json, LlmService.CommitMessageWrapper.class);

        assertNotNull(wrapper);
        assertNotNull(wrapper.messages);
        assertEquals(2, wrapper.messages.size());
        assertEquals("feat(core): add generic arrays support", wrapper.messages.get(0).message);
    }

    @Test
    @DisplayName("parseJson throws on truly invalid JSON")
    void testParseJsonThrowsOnInvalid() {
        assertThrows(Exception.class,
                () -> invokeParseJson("{not valid json", LlmService.CommitMessageWrapper.class));
    }

    // -----------------------------------------------------------------------
    // buildCandidates — via reflection
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("buildCandidates pads to exactly 3 when fewer messages returned")
    void testBuildCandidatesPadsToThree() throws Exception {
        LlmService.CommitMessageWrapper wrapper = new LlmService.CommitMessageWrapper();
        LlmService.LlmCommitMessage msg = new LlmService.LlmCommitMessage();
        msg.message = "feat: only one message";
        msg.reason = "single suggestion";
        wrapper.messages = Collections.singletonList(msg);

        Method method = LlmService.class.getDeclaredMethod("buildCandidates",
                LlmService.CommitMessageWrapper.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CommitMessageCandidate> candidates =
                (List<CommitMessageCandidate>) method.invoke(llmService, wrapper);

        assertEquals(3, candidates.size(), "Must always produce exactly 3 candidates");
        assertEquals("feat: only one message", candidates.get(0).getMessage());
        // Fallback options must be generic but present
        assertNotNull(candidates.get(1).getMessage());
        assertNotNull(candidates.get(2).getMessage());
    }

    @Test
    @DisplayName("buildCandidates handles null wrapper gracefully")
    void testBuildCandidatesNullWrapper() throws Exception {
        Method method = LlmService.class.getDeclaredMethod("buildCandidates",
                LlmService.CommitMessageWrapper.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CommitMessageCandidate> candidates =
                (List<CommitMessageCandidate>) method.invoke(llmService, (Object) null);

        assertEquals(3, candidates.size(), "Null wrapper must produce 3 fallback candidates");
    }

    // -----------------------------------------------------------------------
    // generateLocalFallbackCommitMessages — via reflection
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("local fallback produces 3 candidates without Ollama")
    void testLocalFallbackCommitMessages() throws Exception {
        FileDiff file = FileDiff.builder()
                .filePath("src/main/java/com/example/UserService.java")
                .changeType("MODIFY")
                .rawPatch("@@ -1 +1 @@\n+// changed\n")
                .addedLines(1).removedLines(0).binary(false).ignored(false)
                .build();

        DiffSummary summary = DiffSummary.builder()
                .files(Collections.singletonList(file))
                .totalAddedLines(1)
                .includedFileCount(1)
                .empty(false)
                .build();

        Method method = LlmService.class.getDeclaredMethod(
                "generateLocalFallbackCommitMessages", DiffSummary.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CommitMessageCandidate> candidates =
                (List<CommitMessageCandidate>) method.invoke(llmService, summary);

        assertEquals(3, candidates.size());
        // First candidate should reference the filename
        assertTrue(candidates.get(0).getMessage().contains("UserService.java"),
                "First fallback should reference the changed file: " + candidates.get(0).getMessage());
        // All candidates must follow Conventional Commits type prefix
        for (CommitMessageCandidate c : candidates) {
            assertTrue(c.getMessage().matches("(feat|fix|refactor|chore|docs|build|ci|perf|test)(\\(.*\\))?: .+"),
                    "Candidate must follow Conventional Commits format: " + c.getMessage());
        }
    }

    @Test
    @DisplayName("local fallback produces 3 candidates even with empty diff")
    void testLocalFallbackEmptyDiff() throws Exception {
        DiffSummary emptySummary = DiffSummary.builder()
                .files(new ArrayList<>())
                .totalAddedLines(0)
                .includedFileCount(0)
                .empty(true)
                .build();

        Method method = LlmService.class.getDeclaredMethod(
                "generateLocalFallbackCommitMessages", DiffSummary.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CommitMessageCandidate> candidates =
                (List<CommitMessageCandidate>) method.invoke(llmService, emptySummary);

        assertEquals(3, candidates.size());
        for (CommitMessageCandidate c : candidates) {
            assertNotNull(c.getMessage());
            assertFalse(c.getMessage().isBlank());
        }
    }
}
