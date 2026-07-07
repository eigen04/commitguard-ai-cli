package com.example.commitguard;

import com.example.commitguard.model.*;
import com.example.commitguard.ui.TerminalUiHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link TerminalUiHelper}.
 *
 * <p>Captures {@code System.out} for output assertions.
 * Replaces {@code System.in} for interactive prompt tests.
 * Restores both streams after each test via {@link AfterEach}.
 */
class TerminalUiHelperTest {

    private TerminalUiHelper uiHelper;
    private final ByteArrayOutputStream outContent = new ByteArrayOutputStream();
    private PrintStream originalOut;
    private InputStream originalIn;

    @BeforeEach
    void setUp() {
        System.setProperty("commitguard.terminal.color", "true");
        uiHelper = new TerminalUiHelper();
        originalOut = System.out;
        originalIn  = System.in;
        System.setOut(new PrintStream(outContent, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        System.clearProperty("commitguard.terminal.color");
        System.setOut(originalOut);
        System.setIn(originalIn);
    }

    // -----------------------------------------------------------------------
    // Output formatting
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("printSuccess includes ✓ and the message text")
    void testPrintSuccess() {
        uiHelper.printSuccess("Everything is fine");
        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("Everything is fine"));
        assertTrue(out.contains("✓"));
    }

    @Test
    @DisplayName("printError includes ✖ and the message text")
    void testPrintError() {
        uiHelper.printError("Failure occurred");
        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("Failure occurred"));
        assertTrue(out.contains("✖"));
    }

    @Test
    @DisplayName("printWarning includes ⚠ and the message text")
    void testPrintWarning() {
        uiHelper.printWarning("Potential issue");
        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("Potential issue"));
        assertTrue(out.contains("⚠"));
    }

    @Test
    @DisplayName("printHeader includes === and the header text")
    void testPrintHeader() {
        uiHelper.printHeader("MAIN TITLE");
        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("MAIN TITLE"));
        assertTrue(out.contains("==="));
    }

    // -----------------------------------------------------------------------
    // renderReviewReport — empty report
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("renderReviewReport with empty lists shows clean success message")
    void testRenderEmptyReport() {
        ReviewReport emptyReport = ReviewReport.builder()
                .secretFindings(new ArrayList<>())
                .vulnerabilities(new ArrayList<>())
                .codeSmells(new ArrayList<>())
                .suggestions(new ArrayList<>())
                .summary("Clean build, no issues")
                .build();

        assertDoesNotThrow(() -> uiHelper.renderReviewReport(emptyReport));

        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("COMMITGUARD ANALYSIS REPORT"));
        assertTrue(out.contains("Clean build, no issues"));
        assertTrue(out.contains("No secrets, vulnerabilities, code smells"));
    }

    // -----------------------------------------------------------------------
    // renderReviewReport — null report safety
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("renderReviewReport with null report does not throw")
    void testRenderNullReport() {
        assertDoesNotThrow(() -> uiHelper.renderReviewReport(null));
        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("No review report available") || out.contains("report"));
    }

    // -----------------------------------------------------------------------
    // renderReviewReport — with secret findings
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("renderReviewReport shows secret findings with masked values")
    void testRenderReportWithSecretFindings() {
        SecretFinding secret = SecretFinding.builder()
                .filePath("src/App.java")
                .lineNumber(42)
                .type("AWS Access Key ID")
                .severity(Severity.HIGH)
                .maskedValue("AKIA**********")
                .recommendation("Revoke immediately.")
                .build();

        ReviewReport report = ReviewReport.builder()
                .secretFindings(Collections.singletonList(secret))
                .vulnerabilities(new ArrayList<>())
                .codeSmells(new ArrayList<>())
                .suggestions(new ArrayList<>())
                .summary("Found secrets")
                .build();

        uiHelper.renderReviewReport(report);

        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("AWS Access Key ID"));
        assertTrue(out.contains("AKIA**********"));
        assertTrue(out.contains("src/App.java"));
        // Raw key must NOT appear
        assertFalse(out.contains("AKIAIOSFODNN7EXAMPLE"));
    }

    // -----------------------------------------------------------------------
    // promptConfirmation — EOF / non-interactive safety
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("promptConfirmation returns defaultValue false on EOF")
    void testPromptConfirmationDefaultFalseOnEof() {
        // Empty stream simulates EOF immediately
        System.setIn(new ByteArrayInputStream(new byte[0]));
        boolean result = uiHelper.promptConfirmation("Continue?", false);
        assertFalse(result, "Should return default (false) on EOF");
    }

    @Test
    @DisplayName("promptConfirmation returns defaultValue true on EOF")
    void testPromptConfirmationDefaultTrueOnEof() {
        System.setIn(new ByteArrayInputStream(new byte[0]));
        boolean result = uiHelper.promptConfirmation("Continue?", true);
        assertTrue(result, "Should return default (true) on EOF");
    }

    @Test
    @DisplayName("promptConfirmation returns true when user types 'y'")
    void testPromptConfirmationYes() {
        System.setIn(new ByteArrayInputStream("y\n".getBytes(StandardCharsets.UTF_8)));
        boolean result = uiHelper.promptConfirmation("Continue?", false);
        assertTrue(result);
    }

    @Test
    @DisplayName("promptConfirmation returns false when user types 'n'")
    void testPromptConfirmationNo() {
        System.setIn(new ByteArrayInputStream("n\n".getBytes(StandardCharsets.UTF_8)));
        boolean result = uiHelper.promptConfirmation("Continue?", true);
        assertFalse(result);
    }

    // -----------------------------------------------------------------------
    // promptInput — EOF / non-interactive safety
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("promptInput returns defaultValue on EOF")
    void testPromptInputDefaultOnEof() {
        System.setIn(new ByteArrayInputStream(new byte[0]));
        String result = uiHelper.promptInput("Enter value", "default-value");
        assertEquals("default-value", result);
    }

    @Test
    @DisplayName("promptInput returns trimmed user input when provided")
    void testPromptInputUserValue() {
        System.setIn(new ByteArrayInputStream("  custom input  \n".getBytes(StandardCharsets.UTF_8)));
        String result = uiHelper.promptInput("Enter value", "default");
        assertEquals("custom input", result);
    }

    @Test
    @DisplayName("promptInput returns defaultValue when user presses Enter on blank line")
    void testPromptInputEmptyReturnsDefault() {
        System.setIn(new ByteArrayInputStream("\n".getBytes(StandardCharsets.UTF_8)));
        String result = uiHelper.promptInput("Enter value", "my-default");
        assertEquals("my-default", result);
    }

    // -----------------------------------------------------------------------
    // renderReviewReport — with all finding types
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("renderReviewReport shows vulnerabilities, code smells, and suggestions")
    void testRenderReportWithAllFindingTypes() {
        ReviewFinding vuln = ReviewFinding.builder()
                .filePath("src/Sec.java").severity(Severity.HIGH)
                .title("SQL Injection").category("Security")
                .description("Unsanitized input in query").recommendation("Use prepared statements")
                .build();
        ReviewFinding smell = ReviewFinding.builder()
                .filePath("src/App.java").severity(Severity.MEDIUM)
                .title("Long Method").category("Code Smell")
                .description("Method is 300 lines").recommendation("Extract methods")
                .build();
        ReviewFinding suggestion = ReviewFinding.builder()
                .filePath("src/Util.java").severity(Severity.LOW)
                .title("Add Javadoc").category("Suggestion")
                .description("Public method lacks Javadoc").recommendation("Add documentation")
                .build();

        ReviewReport report = ReviewReport.builder()
                .secretFindings(new ArrayList<>())
                .vulnerabilities(List.of(vuln))
                .codeSmells(List.of(smell))
                .suggestions(List.of(suggestion))
                .summary("Mixed findings report")
                .build();

        assertDoesNotThrow(() -> uiHelper.renderReviewReport(report));

        String out = outContent.toString(StandardCharsets.UTF_8);
        assertTrue(out.contains("SQL Injection"));
        assertTrue(out.contains("Long Method"));
        assertTrue(out.contains("Add Javadoc"));
        assertTrue(out.contains("SECURITY VULNERABILITIES"));
        assertTrue(out.contains("CODE SMELLS"));
        assertTrue(out.contains("SUGGESTIONS"));
    }

    @Test
    @DisplayName("ANSI color codes are disabled in non-TTY logs when property is false")
    void testColorDisabledWhenNoTtyAndPropertyFalse() {
        System.setProperty("commitguard.terminal.color", "false");
        TerminalUiHelper uncoloredHelper = new TerminalUiHelper();
        
        // Reset capture stream
        outContent.reset();
        
        uncoloredHelper.printError("Failure test");
        String out = outContent.toString(StandardCharsets.UTF_8);
        
        // Check that text is printed but does NOT contain ANSI escape codes
        assertTrue(out.contains("Failure test"));
        assertFalse(out.contains("\u001B[31m"), "Should not print ANSI red code");
        assertFalse(out.contains("\u001B[0m"), "Should not print ANSI reset code");
    }
}
