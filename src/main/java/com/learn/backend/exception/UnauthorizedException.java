package com.learn.backend.exception;

/** 401 with the given message, e.g. an invalid, expired or revoked refresh token. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
