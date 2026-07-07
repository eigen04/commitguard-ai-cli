package com.example.commitguard.exception;

public class CommitGuardException extends RuntimeException {
    public CommitGuardException(String message) {
        super(message);
    }

    public CommitGuardException(String message, Throwable cause) {
        super(message, cause);
    }
}
