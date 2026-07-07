package com.example.commitguard.exception;

public class LlmException extends CommitGuardException {
    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
