package com.acme.saas.dto;

import java.time.Instant;
import java.util.List;

public record ApiErrorResponse(
        String error,
        String message,
        int status,
        Instant timestamp,
        List<FieldErrorDetail> details) {

    public ApiErrorResponse(String error, String message, int status) {
        this(error, message, status, Instant.now(), List.of());
    }

    public record FieldErrorDetail(String field, String message) {}
}

