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
public class AppConfig {
    private String ollamaUrl;
    private String model;
    private boolean conventionalCommits;
    private List<String> ignoreFiles;
}
