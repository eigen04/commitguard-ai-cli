package com.example.commitguard;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Spring Boot context smoke test.
 *
 * <p>Verifies that the Spring application context starts up without errors.
 * This test catches dependency injection mistakes, missing beans, and configuration
 * problems that unit tests miss.
 *
 * <p>Ollama is not required: we override Ollama properties to point at a non-existent
 * server. The application context must still load successfully because LLM calls
 * are only made during command execution, not during startup.
 */
@SpringBootTest
@TestPropertySource(properties = {
        // Override Ollama URL to something unreachable — the context must still boot
        "spring.ai.ollama.base-url=http://localhost:0",
        "spring.ai.ollama.chat.options.model=test-model",
        // Disable Spring Shell interactive mode for tests
        "spring.shell.interactive.enabled=false"
})
class CommitGuardApplicationTest {

    @Test
    void contextLoads() {
        // If the Spring context starts without throwing, this test passes.
    }

    @Test
    void testMainCommandLineHelp() {
        // Run the main entrypoint with arguments in non-interactive mode.
        // Verifies that JLine/JNI bindings, command registration, and runners boot cleanly.
        CommitGuardApplication.main(new String[]{"help"});
    }
}
