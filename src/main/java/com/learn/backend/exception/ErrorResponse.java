package com.learn.backend.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learn.backend.dto.response.QuotaResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.List;

@Getter
@Builder
@AllArgsConstructor
public class ErrorResponse {

    private Instant timestamp;
    private int status;
    private String error;
    private String message;
    private List<String> details;
    /** Machine-readable error code, e.g. VALIDATION_FAILED. Omitted when there is none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String code;
    /** The caller's quota, on quota and reward errors. Omitted otherwise. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private QuotaResponse quota;
}
