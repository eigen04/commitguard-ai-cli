package com.example.commitguard.exception;

public class InvalidRepositoryException extends CommitGuardException {
    public InvalidRepositoryException(String message) {
        super(message);
    }
}
