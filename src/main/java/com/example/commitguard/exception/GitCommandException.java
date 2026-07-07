package com.example.commitguard.exception;

public class GitCommandException extends CommitGuardException {
    public GitCommandException(String message) {
        super(message);
    }

    public GitCommandException(String message, Throwable cause) {
        super(message, cause);
    }
}
