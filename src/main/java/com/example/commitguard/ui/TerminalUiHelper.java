package com.example.commitguard.ui;

import com.example.commitguard.model.ReviewFinding;
import com.example.commitguard.model.ReviewReport;
import com.example.commitguard.model.SecretFinding;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;

/**
 * Formats and prints colored terminal output and reads interactive user input.
 *
 * <p>Non-interactive safety: all input methods catch {@link IOException} and EOF
 * ({@code null} readline) and return the specified {@code defaultValue} so the
 * application never hangs in a headless pipeline.
 */
@Component
public class TerminalUiHelper {

    // Check if the stdout is a terminal TTY, or if forced via system property (e.g. for testing color codes)
    private final boolean colorEnabled = System.console() != null || Boolean.getBoolean("commitguard.terminal.color");

    // ANSI escape codes (dynamically set to empty strings in non-TTY log environments)
    private final String RESET  = colorEnabled ? "\u001B[0m" : "";
    private final String BOLD   = colorEnabled ? "\u001B[1m" : "";
    private final String RED    = colorEnabled ? "\u001B[31m" : "";
    private final String GREEN  = colorEnabled ? "\u001B[32m" : "";
    private final String YELLOW = colorEnabled ? "\u001B[33m" : "";
    private final String CYAN   = colorEnabled ? "\u001B[36m" : "";

    // Single shared reader; initialized lazily to avoid issues in tests
    private BufferedReader stdinReader;

    // -----------------------------------------------------------------------
    // Print helpers
    // -----------------------------------------------------------------------

    public void printHeader(String text) {
        System.out.println(CYAN + BOLD + "\n=== " + text + " ===" + RESET);
    }

    public void printSuccess(String text) {
        System.out.println(GREEN + "✓ " + text + RESET);
    }

    public void printWarning(String text) {
        System.out.println(YELLOW + "⚠ " + text + RESET);
    }

    public void printError(String text) {
        System.out.println(RED + BOLD + "✖ " + text + RESET);
    }

    public void printInfo(String text) {
        System.out.println(text);
    }

    public void printSection(String title, String body) {
        System.out.println(CYAN + BOLD + title + RESET);
        System.out.println(body);
    }

    // -----------------------------------------------------------------------
    // Interactive input helpers
    // -----------------------------------------------------------------------

    /**
     * Prompts for a yes/no confirmation.
     * On EOF or exception, returns {@code defaultValue}.
     *
     * @param prompt       the question to display
     * @param defaultValue the value to return when input is absent or invalid
     */
    public boolean promptConfirmation(String prompt, boolean defaultValue) {
        String options = defaultValue ? "[Y/n]" : "[y/N]";
        System.out.print(BOLD + prompt + " " + options + ": " + RESET);
        System.out.flush();
        try {
            String input = readLine();
            if (input == null || input.trim().isEmpty()) return defaultValue;
            String answer = input.trim().toLowerCase();
            if (answer.startsWith("y")) return true;
            if (answer.startsWith("n")) return false;
            return defaultValue;
        } catch (IOException e) {
            return defaultValue;
        }
    }

    /**
     * Prompts for a free-text input.
     * On EOF or exception, returns {@code defaultValue}.
     *
     * @param prompt       the label to display
     * @param defaultValue shown in parentheses; returned when the user presses Enter empty
     */
    public String promptInput(String prompt, String defaultValue) {
        String defaultHint = (defaultValue != null && !defaultValue.isEmpty())
                ? " (" + defaultValue + ")" : "";
        System.out.print(BOLD + prompt + defaultHint + ": " + RESET);
        System.out.flush();
        try {
            String input = readLine();
            if (input == null || input.trim().isEmpty()) return defaultValue;
            return input.trim();
        } catch (IOException e) {
            return defaultValue;
        }
    }

    // -----------------------------------------------------------------------
    // Report rendering
    // -----------------------------------------------------------------------

    public void renderReviewReport(ReviewReport report) {
        if (report == null) {
            printWarning("No review report available.");
            return;
        }

        printHeader("COMMITGUARD ANALYSIS REPORT");

        if (report.getSummary() != null && !report.getSummary().isEmpty()) {
            printInfo(BOLD + "Summary of Changes:" + RESET);
            printInfo(report.getSummary() + "\n");
        }

        // 1. Secrets
        List<SecretFinding> secrets = report.getSecretFindings();
        if (secrets != null && !secrets.isEmpty()) {
            System.out.println(RED + BOLD + "--- ❌ SECRET LEAKS DETECTED (" + secrets.size() + ") ---" + RESET);
            for (SecretFinding f : secrets) {
                System.out.println(RED + BOLD + "Severity: " + f.getSeverity()
                        + " | Type: " + f.getType() + RESET);
                System.out.println("  Location: " + f.getFilePath() + ":" + f.getLineNumber());
                System.out.println("  Masked Value: " + f.getMaskedValue());
                System.out.println("  Recommendation: " + f.getRecommendation());
                System.out.println();
            }
        }

        // 2. Vulnerabilities
        List<ReviewFinding> vulnerabilities = report.getVulnerabilities();
        if (vulnerabilities != null && !vulnerabilities.isEmpty()) {
            System.out.println(RED + BOLD + "--- ☠ SECURITY VULNERABILITIES ("
                    + vulnerabilities.size() + ") ---" + RESET);
            for (ReviewFinding f : vulnerabilities) {
                System.out.println(RED + BOLD + "Severity: " + f.getSeverity()
                        + " | " + f.getTitle() + RESET);
                System.out.println("  Location: " + f.getFilePath());
                System.out.println("  Description: " + f.getDescription());
                System.out.println("  Recommendation: " + f.getRecommendation());
                System.out.println();
            }
        }

        // 3. Code Smells
        List<ReviewFinding> codeSmells = report.getCodeSmells();
        if (codeSmells != null && !codeSmells.isEmpty()) {
            System.out.println(YELLOW + BOLD + "--- ⚠ CODE SMELLS ("
                    + codeSmells.size() + ") ---" + RESET);
            for (ReviewFinding f : codeSmells) {
                System.out.println(YELLOW + BOLD + "Severity: " + f.getSeverity()
                        + " | " + f.getTitle() + RESET);
                System.out.println("  Location: " + f.getFilePath());
                System.out.println("  Description: " + f.getDescription());
                System.out.println("  Recommendation: " + f.getRecommendation());
                System.out.println();
            }
        }

        // 4. Suggestions
        List<ReviewFinding> suggestions = report.getSuggestions();
        if (suggestions != null && !suggestions.isEmpty()) {
            System.out.println(GREEN + BOLD + "--- 💡 SUGGESTIONS ("
                    + suggestions.size() + ") ---" + RESET);
            for (ReviewFinding f : suggestions) {
                System.out.println(GREEN + BOLD + "Severity: " + f.getSeverity()
                        + " | " + f.getTitle() + RESET);
                System.out.println("  Location: " + f.getFilePath());
                System.out.println("  Description: " + f.getDescription());
                System.out.println("  Recommendation: " + f.getRecommendation());
                System.out.println();
            }
        }

        boolean hasAny = (secrets != null && !secrets.isEmpty())
                || (vulnerabilities != null && !vulnerabilities.isEmpty())
                || (codeSmells != null && !codeSmells.isEmpty())
                || (suggestions != null && !suggestions.isEmpty());

        if (!hasAny) {
            printSuccess("No secrets, vulnerabilities, code smells, or suggestions found. Excellent work!");
        }
    }

    // -----------------------------------------------------------------------
    // Private helpers
    // -----------------------------------------------------------------------

    /**
     * Reads a line from stdin. The reader is created once and reused.
     * Returns {@code null} on EOF (same as {@link BufferedReader#readLine()}).
     */
    private String readLine() throws IOException {
        if (stdinReader == null) {
            stdinReader = new BufferedReader(new InputStreamReader(System.in));
        }
        return stdinReader.readLine();
    }
}
