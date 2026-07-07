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
public class DiffSummary {
    private List<FileDiff> files;
    private int totalAddedLines;
    private int totalRemovedLines;
    private int includedFileCount;
    private int ignoredFileCount;
    private boolean empty;
}
