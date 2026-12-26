package com.learn.backend.exception;

/** A feature the request needs isn't available on this server (HTTP 503). */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
