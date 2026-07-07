package com.example.commitguard.service;

import com.example.commitguard.exception.ConfigException;
import com.example.commitguard.model.AppConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

@Slf4j
@Service
public class ConfigService {

    private final ObjectMapper objectMapper;
    private final Path configPath;

    /**
     * Primary constructor used by Spring DI. Resolves config path from the user home directory.
     */
    @Autowired
    public ConfigService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        String userHome = System.getProperty("user.home");
        this.configPath = Paths.get(userHome, ".commit-guard", "config.json");
    }

    /**
     * Private constructor for testing only. Allows injecting a custom config path
     * so tests do not write to the real user home directory.
     */
    private ConfigService(ObjectMapper objectMapper, Path configPath) {
        this.objectMapper = objectMapper;
        this.configPath = configPath;
    }

    /**
     * Static factory method to instantiate ConfigService with a custom configuration path.
     * Prevents constructor injection ambiguity in Spring Boot environment.
     */
    public static ConfigService forTesting(ObjectMapper objectMapper, Path configPath) {
        return new ConfigService(objectMapper, configPath);
    }

    public Path getConfigPath() {
        return configPath;
    }

    public boolean exists() {
        return Files.exists(configPath);
    }

    public AppConfig load() {
        if (!exists()) {
            return defaultConfig();
        }

        try {
            return objectMapper.readValue(configPath.toFile(), AppConfig.class);
        } catch (Exception e) {
            log.warn("Failed to load config from {}. Falling back to defaults. Error: {}", configPath, e.getMessage());
            return defaultConfig();
        }
    }

    public void save(AppConfig config) {
        try {
            File parentDir = configPath.getParent().toFile();
            if (!parentDir.exists()) {
                parentDir.mkdirs();
            }
            objectMapper.writeValue(configPath.toFile(), config);
        } catch (Exception e) {
            throw new ConfigException("Failed to save config to " + configPath, e);
        }
    }

    public AppConfig defaultConfig() {
        return AppConfig.builder()
                .ollamaUrl("http://localhost:11434")
                .model("qwen2.5-coder:1.5b")
                .conventionalCommits(true)
                .ignoreFiles(Arrays.asList(
                        "*.lock",
                        "*-lock.json",
                        "package-lock.json",
                        "pnpm-lock.yaml",
                        "yarn.lock",
                        "target/**",
                        "build/**",
                        "dist/**",
                        ".idea/**",
                        ".vscode/**"
                ))
                .build();
    }
}
