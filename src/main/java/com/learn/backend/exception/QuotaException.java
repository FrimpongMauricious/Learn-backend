package com.learn.backend.exception;

import com.learn.backend.dto.response.QuotaResponse;
import org.springframework.http.HttpStatus;

/**
 * A quota, ticket or reward error with a machine-readable code (QUOTA_EXCEEDED, REWARD_LIMIT, NOT_NEEDED,
 * CLIENT_REWARD_DISABLED, TICKET_NOT_FOUND, TICKET_NOT_USABLE) and, where it helps the app, the current quota.
 */
public class QuotaException extends RuntimeException {

    public static final String QUOTA_EXCEEDED = "QUOTA_EXCEEDED";
    public static final String REWARD_LIMIT = "REWARD_LIMIT";
    public static final String NOT_NEEDED = "NOT_NEEDED";
    public static final String CLIENT_REWARD_DISABLED = "CLIENT_REWARD_DISABLED";
    public static final String TICKET_NOT_FOUND = "TICKET_NOT_FOUND";
    public static final String TICKET_NOT_USABLE = "TICKET_NOT_USABLE";

    private final HttpStatus status;
    private final String code;
    private final QuotaResponse quota;

    public QuotaException(HttpStatus status, String code, String message, QuotaResponse quota) {
        super(message);
        this.status = status;
        this.code = code;
        this.quota = quota;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public QuotaResponse getQuota() {
        return quota;
    }
}
