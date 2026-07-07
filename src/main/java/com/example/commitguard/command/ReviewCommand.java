package com.example.commitguard.command;

import com.example.commitguard.service.CommitWorkflowService;
import org.springframework.shell.standard.ShellComponent;
import org.springframework.shell.standard.ShellMethod;
import org.springframework.shell.standard.ShellOption;

@ShellComponent
public class ReviewCommand {

    private final CommitWorkflowService workflowService;

    public ReviewCommand(CommitWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @ShellMethod(key = "commit-guard review", value = "Analyze staged changes or a specific commit for security issues, smells, and optimizations.")
    public void review(
            @ShellOption(value = {"-c", "--commit"}, defaultValue = ShellOption.NULL, help = "Git commit hash to review (defaults to staged changes).")
            String commit,
            @ShellOption(value = {"--no-ai"}, arity = 0, defaultValue = "false", help = "Disable AI processing, displaying local static findings only.")
            boolean noAi) {
        workflowService.runReviewWorkflow(commit, noAi);
    }
}
