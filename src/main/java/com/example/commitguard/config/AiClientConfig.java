package com.example.commitguard.config;

import org.springframework.context.annotation.Configuration;

@Configuration
public class AiClientConfig {
    // Note: The OllamaChatModel is created programmatically on-demand in LlmService 
    // to dynamically support the user's custom base URL and model configured at runtime.
}
