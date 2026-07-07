package com.example.commitguard.model;

import java.util.List;

/**
 * Immutable result of a secret scan operation.
 * Contains the detected findings (for UI display) and a version of the
 * DiffSummary where all raw patches have had secret values replaced with
 * their masked equivalents so that no plaintext credential ever reaches the LLM.
 */
public record SecretScanResult(
        List<SecretFinding> findings,
        DiffSummary redactedSummary
) {}
