package com.example.commitguard.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewFinding {
    private String filePath;
    private Severity severity;
    private String category; // e.g. "Security", "Code Smell", "Suggestion"
    private String title;
    private String description;
    private String recommendation;
}
