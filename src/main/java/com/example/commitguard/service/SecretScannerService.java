package com.example.commitguard.service;

import com.example.commitguard.model.*;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scans staged diff lines for hardcoded secrets and credentials.
 *
 * <p>Security contract:
 * <ol>
 *   <li>Only added lines (starting with {@code +}) are scanned — removed lines are ignored.</li>
 *   <li>Raw secret values are <strong>never</strong> stored, logged, or returned.</li>
 *   <li>{@link #scanAndRedact(DiffSummary)} returns both the masked findings (for UI display)
 *       <em>and</em> a new {@link DiffSummary} whose {@code rawPatch} strings have had every
 *       matched secret replaced with its masked form. This ensures the LLM prompt never
 *       contains plaintext credentials.</li>
 * </ol>
 */
@Service
public class SecretScannerService {

    // -----------------------------------------------------------------------
    // Internal pattern descriptor
    // -----------------------------------------------------------------------

    private static final class SecretPattern {
        final Pattern pattern;
        final String name;
        final Severity severity;
        final String recommendation;

        SecretPattern(String regex, String name, Severity severity, String recommendation) {
            this.pattern = Pattern.compile(regex);
            this.name = name;
            this.severity = severity;
            this.recommendation = recommendation;
        }
    }

    private final List<SecretPattern> secretPatterns = new ArrayList<>();

    public SecretScannerService() {
        // AWS Access Key ID
        secretPatterns.add(new SecretPattern(
                "(?:AKIA|ASIP|AROA|AIDA)[A-Z0-9]{16}",
                "AWS Access Key ID",
                Severity.HIGH,
                "Revoke this AWS Access Key immediately and rotate keys. Use IAM Roles or Vault instead."
        ));

        // GitHub Token (ghp_, gho_, ghs_, ghu_, ghq_, etc.)
        secretPatterns.add(new SecretPattern(
                "gh[opsu]_[a-zA-Z0-9]{36,255}",
                "GitHub Access Token",
                Severity.CRITICAL,
                "Revoke the GitHub token immediately. Use environment variables or GitHub Secrets."
        ));

        // OpenAI API Key
        secretPatterns.add(new SecretPattern(
                "sk-(?:proj-)?[a-zA-Z0-9]{20,}",
                "OpenAI API Key",
                Severity.CRITICAL,
                "Revoke the OpenAI API key. Use environment variables or vault storage."
        ));

        // Stripe API Key
        secretPatterns.add(new SecretPattern(
                "(?:sk|rk)_(?:live|test)_[0-9a-zA-Z]{24}",
                "Stripe Secret Key",
                Severity.CRITICAL,
                "Revoke the Stripe key immediately and rotate to a new key."
        ));

        // Private Key Block
        secretPatterns.add(new SecretPattern(
                "-----BEGIN [A-Z ]+ PRIVATE KEY-----",
                "Private Key Block",
                Severity.CRITICAL,
                "Do not commit private keys to repositories. Add this file to .gitignore and rotate the key."
        ));

        // Database URL with Credentials
        secretPatterns.add(new SecretPattern(
                "(?i)(?:mongodb(?:\\+srv)?|postgres(?:ql)?|mysql|mariadb|oracle|mssql|jdbc:mysql|jdbc:postgresql)://[a-zA-Z0-9_.-]+:[^@\\s]+@[a-zA-Z0-9_.-]+",
                "Database Connection URL with Credentials",
                Severity.CRITICAL,
                "Remove credentials from the connection string. Inject username/password using environment variables."
        ));

        // JWT
        secretPatterns.add(new SecretPattern(
                "eyJ[A-Za-z0-9-_=]+\\.eyJ[A-Za-z0-9-_=]+\\.[A-Za-z0-9-_.+/=]*",
                "JSON Web Token (JWT)",
                Severity.HIGH,
                "Rotate the JWT. Use secure session tokens and dynamic configuration."
        ));

        // Password Assignment
        secretPatterns.add(new SecretPattern(
                "(?i)(?:password|passwd|pwd)\\s*[:=]\\s*['\"]([^'\"]{4,})['\"]",
                "Hardcoded Password Assignment",
                Severity.HIGH,
                "Inject password dynamically using properties, environment variables, or config servers."
        ));

        // Generic API Key Assignment
        secretPatterns.add(new SecretPattern(
                "(?i)(?:api[_-]?key|secret|token|auth[_-]?key|client[_-]?secret)\\s*[:=]\\s*['\"]?([a-zA-Z0-9\\-_=]{8,})['\"]?",
                "Generic Hardcoded Credential",
                Severity.HIGH,
                "Externalize credentials into environment variables or a configuration registry."
        ));
    }

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Scans the diff for secrets and returns both the masked findings and a
     * redacted copy of the {@link DiffSummary} where every matched secret value
     * has been replaced with its masked form inside {@link FileDiff#getRawPatch()}.
     *
     * <p>This is the <strong>only method that should be called before an LLM
     * invocation</strong>. Use {@link SecretScanResult#redactedSummary()} as
     * the source for the LLM prompt.
     */
    public SecretScanResult scanAndRedact(DiffSummary summary) {
        List<SecretFinding> findings = new ArrayList<>();
        List<FileDiff> redactedFiles = new ArrayList<>();

        if (summary == null || summary.isEmpty()) {
            return new SecretScanResult(findings,
                    summary != null ? summary : DiffSummary.builder()
                            .files(new ArrayList<>()).build());
        }

        for (FileDiff file : summary.getFiles()) {
            if (file.isIgnored() || file.isBinary() || file.getRawPatch() == null) {
                redactedFiles.add(file); // keep as-is
                continue;
            }

            String[] lines = file.getRawPatch().split("\n", -1);
            int nextLineNumber = 0;
            StringBuilder redactedPatch = new StringBuilder();

            for (String line : lines) {
                // Parse hunk header to track line numbers
                if (line.startsWith("@@ ")) {
                    nextLineNumber = parseHunkStartLine(line);
                    redactedPatch.append(line).append("\n");
                    continue;
                }

                // Only scan added lines; skip removed lines and context lines
                if (line.startsWith("+") && !line.startsWith("+++ ")) {
                    String lineContent = line.substring(1); // strip leading '+'
                    String redactedContent = lineContent;

                    for (SecretPattern sp : secretPatterns) {
                        Matcher matcher = sp.pattern.matcher(redactedContent);
                        StringBuffer sb = new StringBuffer();
                        boolean matched = false;

                        while (matcher.find()) {
                            // Determine the secret value for masking and false-positive check
                            String fullMatch = matcher.group();
                            String secretVal = (matcher.groupCount() >= 1 && matcher.group(1) != null)
                                    ? matcher.group(1)
                                    : fullMatch;

                            if (isFalsePositive(secretVal, sp.name)) {
                                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group()));
                                continue;
                            }

                            String masked = maskSecret(secretVal);

                            // Record the finding (masked only — raw secret is never stored)
                            findings.add(SecretFinding.builder()
                                    .filePath(file.getFilePath())
                                    .lineNumber(nextLineNumber)
                                    .type(sp.name)
                                    .severity(sp.severity)
                                    .maskedValue(masked)
                                    .recommendation(sp.recommendation)
                                    .build());

                            // Replace the secret in the line with its masked form
                            String replacement = matcher.group().replace(secretVal, masked);
                            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
                            matched = true;
                        }
                        matcher.appendTail(sb);

                        if (matched) {
                            redactedContent = sb.toString();
                            break;
                        }
                    }

                    redactedPatch.append("+").append(redactedContent).append("\n");
                    nextLineNumber++;
                } else {
                    // Removed line or context line — just copy through, no scanning
                    redactedPatch.append(line).append("\n");
                    if (!line.startsWith("-") && !line.startsWith("--- ")) {
                        nextLineNumber++;
                    }
                }
            }

            // Build a new FileDiff with the redacted patch
            FileDiff redacted = FileDiff.builder()
                    .filePath(file.getFilePath())
                    .changeType(file.getChangeType())
                    .rawPatch(redactedPatch.toString())
                    .addedLines(file.getAddedLines())
                    .removedLines(file.getRemovedLines())
                    .binary(file.isBinary())
                    .ignored(file.isIgnored())
                    .build();

            redactedFiles.add(redacted);
        }

        // Rebuild DiffSummary with the redacted file list
        DiffSummary redactedSummary = DiffSummary.builder()
                .files(redactedFiles)
                .totalAddedLines(summary.getTotalAddedLines())
                .totalRemovedLines(summary.getTotalRemovedLines())
                .includedFileCount(summary.getIncludedFileCount())
                .ignoredFileCount(summary.getIgnoredFileCount())
                .empty(summary.isEmpty())
                .build();

        return new SecretScanResult(findings, redactedSummary);
    }

    /**
     * Convenience method: returns only the list of findings without redacting.
     * Use {@link #scanAndRedact(DiffSummary)} when preparing a diff for the LLM.
     */
    public List<SecretFinding> scan(DiffSummary summary) {
        return scanAndRedact(summary).findings();
    }

    public boolean hasHighSeverityFindings(List<SecretFinding> findings) {
        if (findings == null) return false;
        for (SecretFinding f : findings) {
            if (f.getSeverity() == Severity.HIGH || f.getSeverity() == Severity.CRITICAL) {
                return true;
            }
        }
        return false;
    }

    // -----------------------------------------------------------------------
    // Private helpers
    // -----------------------------------------------------------------------

    private int parseHunkStartLine(String hunkHeader) {
        // Format: @@ -old,count +new,count @@
        int plusIdx = hunkHeader.indexOf("+");
        if (plusIdx == -1) return 1;
        try {
            int spaceOrAt = hunkHeader.indexOf(" ", plusIdx);
            if (spaceOrAt == -1) spaceOrAt = hunkHeader.indexOf("@@", plusIdx);
            String raw = (spaceOrAt != -1)
                    ? hunkHeader.substring(plusIdx + 1, spaceOrAt)
                    : hunkHeader.substring(plusIdx + 1);
            // Strip comma-count part
            int comma = raw.indexOf(",");
            return Integer.parseInt(comma != -1 ? raw.substring(0, comma) : raw);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private boolean isFalsePositive(String value, String type) {
        if (value == null) return true;
        String v = value.toLowerCase().trim();
        return v.equals("placeholder") ||
                v.equals("your_api_key") ||
                v.equals("your-api-key") ||
                v.equals("mysecretkey") ||
                v.equals("password") ||
                v.equals("db_password") ||
                v.equals("admin") ||
                v.equals("root") ||
                v.equals("null") ||
                v.equals("true") ||
                v.equals("false") ||
                v.equals("none") ||
                v.equals("dummy") ||
                v.equals("test") ||
                v.equals("config") ||
                v.equals("default") ||
                v.equals("undefined") ||
                v.length() < 6;
    }

    private String maskSecret(String secret) {
        if (secret == null || secret.isEmpty()) return "";

        if (secret.startsWith("sk-proj-") && secret.length() > 10) {
            return "sk-proj-" + secret.substring(8, Math.min(10, secret.length())) + "**********";
        }
        if (secret.startsWith("ghp_") && secret.length() > 6) {
            return "ghp_" + secret.substring(4, Math.min(6, secret.length())) + "**********";
        }
        if (secret.startsWith("sk_live_") && secret.length() > 10) {
            return "sk_live_" + secret.substring(8, Math.min(10, secret.length())) + "**********";
        }

        int visibleLength = Math.max(3, Math.min(6, secret.length() / 3));
        return secret.substring(0, Math.min(visibleLength, secret.length())) + "**********";
    }
}
