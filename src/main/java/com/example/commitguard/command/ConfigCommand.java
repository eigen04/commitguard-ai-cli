package com.example.commitguard.command;

import com.example.commitguard.model.AppConfig;
import com.example.commitguard.service.ConfigService;
import com.example.commitguard.ui.TerminalUiHelper;
import org.springframework.shell.standard.ShellComponent;
import org.springframework.shell.standard.ShellMethod;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@ShellComponent
public class ConfigCommand {

    private final ConfigService configService;
    private final TerminalUiHelper uiHelper;

    public ConfigCommand(ConfigService configService, TerminalUiHelper uiHelper) {
        this.configService = configService;
        this.uiHelper = uiHelper;
    }

    @ShellMethod(key = "commit-guard configure", value = "Interactively configure CommitGuard credentials, models, and file filters.")
    public void configure() {
        uiHelper.printHeader("COMMITGUARD INTERACTIVE CONFIGURATION");

        AppConfig current = configService.load();

        String ollamaUrl = uiHelper.promptInput("Ollama base URL", current.getOllamaUrl());
        String model = uiHelper.promptInput("Model name", current.getModel());

        boolean conventional = uiHelper.promptConfirmation("Enforce Conventional Commits?", current.isConventionalCommits());

        String ignorePatternsStr = current.getIgnoreFiles() != null ? String.join(", ", current.getIgnoreFiles()) : "";
        String ignorePatternsInput = uiHelper.promptInput("Ignore file patterns (comma-separated)", ignorePatternsStr);

        List<String> ignoreFiles = Arrays.stream(ignorePatternsInput.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());

        AppConfig updated = AppConfig.builder()
            .ollamaUrl(ollamaUrl)
            .model(model)
            .conventionalCommits(conventional)
            .ignoreFiles(ignoreFiles)
            .build();

        configService.save(updated);
        uiHelper.printSuccess("Configuration saved successfully to " + configService.getConfigPath());
    }

    @ShellMethod(key = "commit-guard config-show", value = "Display the current configuration settings.")
    public void configShow() {
        uiHelper.printHeader("CURRENT COMMITGUARD CONFIGURATION");
        AppConfig config = configService.load();
        uiHelper.printInfo("Config Path: " + configService.getConfigPath());
        uiHelper.printInfo("Ollama URL: " + config.getOllamaUrl());
        uiHelper.printInfo("Model:      " + config.getModel());
        uiHelper.printInfo("Conventional Commits Enforced: " + config.isConventionalCommits());
        uiHelper.printInfo("Ignored Patterns: " + (config.getIgnoreFiles() != null ? String.join(", ", config.getIgnoreFiles()) : "None"));
    }
}
