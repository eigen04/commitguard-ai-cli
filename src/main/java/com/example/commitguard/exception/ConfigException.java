package com.example.commitguard.exception;

public class ConfigException extends CommitGuardException {
    public ConfigException(String message) {
        super(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
