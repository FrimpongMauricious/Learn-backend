package com.learn.backend.exception;

import java.util.List;

/** 400 VALIDATION_FAILED with one detail per problem (e.g. "questions[2]: ..."). */
public class ValidationFailedException extends RuntimeException {

    private final List<String> details;

    public ValidationFailedException(List<String> details) {
        super("Validation failed");
        this.details = List.copyOf(details);
    }

    public List<String> getDetails() {
        return details;
    }
}
