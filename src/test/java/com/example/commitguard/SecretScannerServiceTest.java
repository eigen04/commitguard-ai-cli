package com.example.commitguard;

import com.example.commitguard.model.*;
import com.example.commitguard.service.SecretScannerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link SecretScannerService}.
 *
 * <p>Key security assertions:
 * <ul>
 *   <li>All expected secret types are detected.</li>
 *   <li>Raw secret values are never present in {@link SecretFinding#getMaskedValue()}.</li>
 *   <li>Raw secret values are never present in the redacted {@link FileDiff#getRawPatch()}
 *       returned by {@link SecretScannerService#scanAndRedact(DiffSummary)}.</li>
 *   <li>Removed lines (starting with {@code -}) are never scanned.</li>
 *   <li>Diff header lines ({@code +++ }) are not treated as added code.</li>
 * </ul>
 */
class SecretScannerServiceTest {

    private SecretScannerService scanner;

    @BeforeEach
    void setUp() {
        scanner = new SecretScannerService();
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /** Builds a minimal single-file DiffSummary with the given patch content. */
    private DiffSummary summaryOf(String filePath, String patch) {
        FileDiff fd = FileDiff.builder()
                .filePath(filePath)
                .changeType("MODIFY")
                .rawPatch(patch)
                .binary(false)
                .ignored(false)
                .build();
        return DiffSummary.builder()
                .files(Collections.singletonList(fd))
                .totalAddedLines(1)
                .includedFileCount(1)
                .empty(false)
                .build();
    }

    // -----------------------------------------------------------------------
    // AWS Access Key
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("AWS Access Key ID is detected and masked")
    void testDetectAwsKey() {
        String patch = "@@ -1,5 +1,6 @@\n"
                + " public class Main {\n"
                + "+    private String awsKey = \"AKIAIOSFODNN7EXAMPLE\";\n"
                + " }";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("src/Main.java", patch));

        assertEquals(1, result.findings().size());
        SecretFinding f = result.findings().get(0);
        assertEquals("AWS Access Key ID", f.getType());
        assertEquals("src/Main.java", f.getFilePath());
        assertEquals(Severity.HIGH, f.getSeverity());

        // Masked value must start with AKIA but must not be the full raw key
        assertTrue(f.getMaskedValue().startsWith("AKIA"));
        assertTrue(f.getMaskedValue().contains("**********"));
        assertFalse(f.getMaskedValue().equals("AKIAIOSFODNN7EXAMPLE"),
                "Raw AWS key must not appear in maskedValue");

        // Redacted patch must NOT contain the raw key
        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains("AKIAIOSFODNN7EXAMPLE"),
                "Raw AWS key must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // GitHub Token
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("GitHub token is detected and redacted from patch")
    void testDetectGitHubToken() {
        String rawToken = "ghp_123456789012345678901234567890123456";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+github_token = \"" + rawToken + "\"\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("config.py", patch));

        assertEquals(1, result.findings().size());
        SecretFinding f = result.findings().get(0);
        assertEquals("GitHub Access Token", f.getType());
        assertEquals(Severity.CRITICAL, f.getSeverity());
        assertTrue(f.getMaskedValue().startsWith("ghp_"));
        assertFalse(f.getMaskedValue().equals(rawToken));

        // Redacted patch must NOT contain the raw token
        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawToken),
                "Raw GitHub token must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // OpenAI API Key
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("OpenAI API key is detected, masked with correct prefix, and redacted from patch")
    void testDetectOpenAiKey() {
        String rawKey = "sk-proj-abc12345678901234567890";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+apiKey = \"" + rawKey + "\"\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("app.js", patch));

        assertEquals(1, result.findings().size());
        SecretFinding f = result.findings().get(0);
        assertEquals("OpenAI API Key", f.getType());
        assertEquals(Severity.CRITICAL, f.getSeverity());
        assertTrue(f.getMaskedValue().startsWith("sk-proj-"),
                "Masked value should retain prefix: " + f.getMaskedValue());
        assertTrue(f.getMaskedValue().contains("**********"));

        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawKey),
                "Raw OpenAI key must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // Stripe Secret Key
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("Stripe secret key is detected and redacted")
    void testDetectStripeKey() {
        String rawKey = "sk_" + "live_" + "abcdefghij012345678901234";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+STRIPE_SECRET = \"" + rawKey + "\"\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("payment.js", patch));

        assertFalse(result.findings().isEmpty(), "Should detect Stripe key");
        SecretFinding f = result.findings().get(0);
        assertEquals(Severity.CRITICAL, f.getSeverity());

        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawKey),
                "Raw Stripe key must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // JWT
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("JWT token is detected and redacted")
    void testDetectJwt() {
        // A valid-looking JWT (three base64url segments)
        String rawJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+String token = \"" + rawJwt + "\";\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("Auth.java", patch));

        assertFalse(result.findings().isEmpty(), "Should detect JWT");
        assertEquals(Severity.HIGH, result.findings().get(0).getSeverity());

        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawJwt),
                "Raw JWT must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // Hardcoded Password Assignment
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("hardcoded password assignment is detected and redacted")
    void testDetectPasswordAssignment() {
        String rawPassword = "superSecretAdminPassword123";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+db_password = \"" + rawPassword + "\"\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("db.properties", patch));

        assertEquals(1, result.findings().size());
        SecretFinding f = result.findings().get(0);
        assertEquals("Hardcoded Password Assignment", f.getType());
        assertEquals(Severity.HIGH, f.getSeverity());
        assertFalse(f.getMaskedValue().contains(rawPassword),
                "Raw password must not appear in maskedValue");

        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawPassword),
                "Raw password must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // Database URL with credentials
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("database connection URL with embedded credentials is detected")
    void testDetectDatabaseUrl() {
        String rawUrl = "postgresql://admin:s3cr3tP@ss@db.example.com";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+String dbUrl = \"" + rawUrl + "\";\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("Config.java", patch));

        assertFalse(result.findings().isEmpty(), "Should detect DB URL with credentials");
        assertEquals(Severity.CRITICAL, result.findings().get(0).getSeverity());

        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawUrl),
                "Raw DB URL must not appear in redacted patch");
    }

    // -----------------------------------------------------------------------
    // Removed lines must be ignored
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("secret on a removed line (-) is not reported")
    void testIgnoreRemovedLines() {
        String patch = "@@ -1,3 +1,2 @@\n"
                + "-apiKey = \"sk-proj-abc12345678901234567890\"\n"   // removed — must be ignored
                + "+apiKey = getEnv(\"OPENAI_API_KEY\")\n";          // added — clean

        SecretScanResult result = scanner.scanAndRedact(summaryOf("app.js", patch));
        assertTrue(result.findings().isEmpty(),
                "Secret on a removed line must not be reported");
    }

    // -----------------------------------------------------------------------
    // Diff header lines must not be treated as added code
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("+++ diff header lines are not scanned as added code")
    void testIgnorePlusPlusHeader() {
        // The +++ line itself must not trigger any scan
        String patch = "+++ b/src/App.java\n"
                + "@@ -1,1 +1,1 @@\n"
                + "+String normal = \"hello\";\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("src/App.java", patch));
        assertTrue(result.findings().isEmpty(),
                "+++ header must not be treated as an added code line");
    }

    // -----------------------------------------------------------------------
    // Binary and ignored files are skipped
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("binary file patch is skipped")
    void testSkipBinaryFile() {
        FileDiff binaryFile = FileDiff.builder()
                .filePath("logo.png")
                .changeType("MODIFY")
                .rawPatch(null)
                .binary(true)
                .ignored(false)
                .build();

        DiffSummary summary = DiffSummary.builder()
                .files(Collections.singletonList(binaryFile))
                .includedFileCount(1)
                .empty(false)
                .build();

        SecretScanResult result = scanner.scanAndRedact(summary);
        assertTrue(result.findings().isEmpty(), "Binary file should not be scanned");
    }

    @Test
    @DisplayName("ignored file patch is skipped")
    void testSkipIgnoredFile() {
        FileDiff ignored = FileDiff.builder()
                .filePath("package-lock.json")
                .changeType("MODIFY")
                .rawPatch("@@ -1 +1 @@\n+apiKey = \"sk-proj-abc12345678901234567890\"\n")
                .binary(false)
                .ignored(true)  // explicitly marked ignored
                .build();

        DiffSummary summary = DiffSummary.builder()
                .files(Collections.singletonList(ignored))
                .ignoredFileCount(1)
                .empty(true)
                .build();

        SecretScanResult result = scanner.scanAndRedact(summary);
        assertTrue(result.findings().isEmpty(), "Ignored file should not be scanned");
    }

    @Test
    @DisplayName("Private Key Block is detected and redacted from patch")
    void testDetectPrivateKeyBlock() {
        String patch = "@@ -1,3 +1,5 @@\n"
                + "+-----BEGIN RSA PRIVATE KEY-----\n"
                + "+MIIEowIBAAKCAQEA0Yp...\n"
                + "+-----END RSA PRIVATE KEY-----\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("id_rsa", patch));

        assertEquals(1, result.findings().size(), "Should find 1 private key block");
        SecretFinding f = result.findings().get(0);
        assertEquals("Private Key Block", f.getType());
        assertEquals("id_rsa", f.getFilePath());
        assertEquals(Severity.CRITICAL, f.getSeverity());

        // Assert redaction from patch
        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains("-----BEGIN RSA PRIVATE KEY-----"),
                "Raw private key header must be redacted from patch");
        assertTrue(redactedPatch.contains("-----B**********"),
                "Redacted patch should contain masked placeholder");
    }

    // -----------------------------------------------------------------------
    // hasHighSeverityFindings helper
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("hasHighSeverityFindings returns true for HIGH severity")
    void testHasHighSeverityFindings() {
        SecretFinding high = SecretFinding.builder()
                .severity(Severity.HIGH).type("test").filePath("x").maskedValue("x").build();
        assertTrue(scanner.hasHighSeverityFindings(List.of(high)));
    }

    @Test
    @DisplayName("hasHighSeverityFindings returns false for LOW severity only")
    void testNoHighSeverityFindings() {
        SecretFinding low = SecretFinding.builder()
                .severity(Severity.LOW).type("test").filePath("x").maskedValue("x").build();
        assertFalse(scanner.hasHighSeverityFindings(List.of(low)));
    }

    @Test
    @DisplayName("hasHighSeverityFindings returns false for null/empty list")
    void testNullFindingsHasNone() {
        assertFalse(scanner.hasHighSeverityFindings(null));
        assertFalse(scanner.hasHighSeverityFindings(List.of()));
    }

    @Test
    @DisplayName("OpenAI API key without quotes is detected, masked, and redacted from patch")
    void testDetectUnquotedOpenAiKeyAndGenericMatching() {
        String rawKey = "sk-proj-abc123456789SECRETSECRETSECRET";
        String patch = "@@ -1,3 +1,4 @@\n"
                + "+OPENAI_API_KEY=" + rawKey + "\n";

        SecretScanResult result = scanner.scanAndRedact(summaryOf("secrets.env", patch));

        assertFalse(result.findings().isEmpty(), "Should find unquoted OpenAI API key");
        SecretFinding f = result.findings().get(0);
        assertEquals("OpenAI API Key", f.getType());
        assertEquals(Severity.CRITICAL, f.getSeverity());
        assertEquals("sk-proj-ab**********", f.getMaskedValue());

        // Assert redaction from patch
        String redactedPatch = result.redactedSummary().getFiles().get(0).getRawPatch();
        assertFalse(redactedPatch.contains(rawKey), "Raw key must be redacted");
        assertTrue(redactedPatch.contains("sk-proj-ab**********"), "Redacted patch must contain masked value");
    }
}
