package com.example.commitguard.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileDiff {
    private String filePath;
    private String changeType; // e.g. "ADD", "MODIFY", "DELETE", "RENAME"
    private String rawPatch;
    private int addedLines;
    private int removedLines;
    private boolean binary;
    private boolean ignored;
}
