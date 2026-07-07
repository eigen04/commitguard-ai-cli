package com.example.commitguard;

import com.example.commitguard.model.AppConfig;
import com.example.commitguard.service.ConfigService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ConfigService}.
 *
 * <p>Uses a JUnit 5 {@code @TempDir} to inject a temporary directory so tests
 * never read from or write to the real {@code ~/.commit-guard/config.json}.
 * The package-private constructor {@code ConfigService(ObjectMapper, Path)} is
 * used deliberately to inject the temp path.
 */
class ConfigServiceTest {

    private ObjectMapper objectMapper;
    private ConfigService configService;
    private Path tempConfigPath;

    @BeforeEach
    void setUp(@TempDir Path tempDir) {
        objectMapper = new ObjectMapper();
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        objectMapper.configure(SerializationFeature.INDENT_OUTPUT, true);
        tempConfigPath = tempDir.resolve("config.json");
        // Use the static factory method — does NOT touch user home dir
        configService = ConfigService.forTesting(objectMapper, tempConfigPath);
    }

    // -----------------------------------------------------------------------
    // Default config
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("returns default config when no file exists")
    void testLoadDefaultConfigWhenMissing() {
        assertFalse(configService.exists());
        AppConfig config = configService.load();

        assertNotNull(config);
        assertEquals("http://localhost:11434", config.getOllamaUrl());
        assertEquals("qwen2.5-coder:1.5b", config.getModel());
        assertTrue(config.isConventionalCommits());
        assertNotNull(config.getIgnoreFiles());
        assertFalse(config.getIgnoreFiles().isEmpty());
        // Default list must include common lock files and build folders
        assertTrue(config.getIgnoreFiles().contains("*.lock"));
        assertTrue(config.getIgnoreFiles().stream()
                .anyMatch(p -> p.startsWith("target")));
    }

    // -----------------------------------------------------------------------
    // Save and load round-trip
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("saved config can be loaded back with same values")
    void testSaveAndLoadConfig() {
        AppConfig config = AppConfig.builder()
                .ollamaUrl("http://test-server:11434")
                .model("llama3:latest")
                .conventionalCommits(false)
                .ignoreFiles(Collections.singletonList("*.txt"))
                .build();

        configService.save(config);
        assertTrue(configService.exists());

        AppConfig loaded = configService.load();
        assertNotNull(loaded);
        assertEquals("http://test-server:11434", loaded.getOllamaUrl());
        assertEquals("llama3:latest", loaded.getModel());
        assertFalse(loaded.isConventionalCommits());
        assertEquals(1, loaded.getIgnoreFiles().size());
        assertEquals("*.txt", loaded.getIgnoreFiles().get(0));
    }

    // -----------------------------------------------------------------------
    // Invalid config fallback
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("invalid JSON in config file returns default config without throwing")
    void testLoadInvalidConfigReturnsDefault() throws IOException {
        // Write syntactically invalid JSON
        Files.writeString(tempConfigPath, "{invalid-json: true");

        assertTrue(configService.exists());

        AppConfig config = configService.load(); // Must not throw

        assertNotNull(config);
        // Must fall back to defaults
        assertEquals("http://localhost:11434", config.getOllamaUrl());
        assertEquals("qwen2.5-coder:1.5b", config.getModel());
        assertTrue(config.isConventionalCommits());
    }

    // -----------------------------------------------------------------------
    // Directory auto-creation
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("save creates parent directories automatically")
    void testSaveCreatesParentDirectory(@TempDir Path newTempRoot) throws IOException {
        // Use a deeply nested path that does not yet exist
        Path deepConfigPath = newTempRoot.resolve("nested").resolve("dirs").resolve("config.json");
        ConfigService deepService = ConfigService.forTesting(objectMapper, deepConfigPath);

        assertFalse(Files.exists(deepConfigPath));

        AppConfig config = AppConfig.builder()
                .ollamaUrl("http://localhost:11434")
                .model("test")
                .conventionalCommits(true)
                .ignoreFiles(Collections.emptyList())
                .build();

        // Should not throw even though the directories don't exist yet
        assertDoesNotThrow(() -> deepService.save(config));
        assertTrue(Files.exists(deepConfigPath));
    }

    // -----------------------------------------------------------------------
    // Config path is accessible
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("getConfigPath returns the injected temp path, not user home")
    void testConfigPathIsTemporaryPath() {
        Path path = configService.getConfigPath();
        assertNotNull(path);
        assertEquals(tempConfigPath, path);
        // Must NOT point to the real user home
        assertFalse(path.toString().contains(".commit-guard"),
                "Test config path must not be in the real user home directory");
    }
}
