package com.example.commitguard.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewReport {
    private List<SecretFinding> secretFindings;
    private List<ReviewFinding> vulnerabilities;
    private List<ReviewFinding> codeSmells;
    private List<ReviewFinding> suggestions;
    private String summary;
}
