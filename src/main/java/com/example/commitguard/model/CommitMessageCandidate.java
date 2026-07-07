package com.example.commitguard.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommitMessageCandidate {
    private int optionNumber;
    private String message;
    private String reason;
}
