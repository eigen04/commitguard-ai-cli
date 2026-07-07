package com.example.commitguard.command;

import com.example.commitguard.service.CommitWorkflowService;
import org.springframework.shell.standard.ShellComponent;
import org.springframework.shell.standard.ShellMethod;
import org.springframework.shell.standard.ShellOption;

@ShellComponent
public class CommitCommand {

    private final CommitWorkflowService workflowService;

    public CommitCommand(CommitWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @ShellMethod(key = "commit-guard commit", value = "Scan staged changes, run secret checks, and create an AI-assisted Conventional Commit.")
    public void commit(
            @ShellOption(value = {"--dry-run"}, arity = 0, defaultValue = "false", help = "Simulate the commit process without executing git commit.")
            boolean dryRun,
            @ShellOption(value = {"--no-ai"}, arity = 0, defaultValue = "false", help = "Disable AI processing, using local security scan and fallback templates.")
            boolean noAi) {
        workflowService.runCommitWorkflow(dryRun, noAi);
    }
}
