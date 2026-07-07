package com.example.commitguard.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SecretFinding {
    private String filePath;
    private int lineNumber;
    private String type; // e.g. "AWS Access Key"
    private Severity severity;
    private String maskedValue;
    private String recommendation;
}
