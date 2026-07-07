package com.example.commitguard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "commitguard")
public class AppProperties {
    private Diff diff = new Diff();
    private Git git = new Git();
    private Ai ai = new Ai();

    @Data
    public static class Diff {
        private int maxChars = 20000;
    }

    @Data
    public static class Git {
        private int timeoutSeconds = 15;
    }

    @Data
    public static class Ai {
        private boolean retryOnJsonFailure = true;
    }
}
