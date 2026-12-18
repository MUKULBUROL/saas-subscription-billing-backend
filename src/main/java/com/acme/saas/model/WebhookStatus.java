package com.acme.saas.model;

public enum WebhookStatus {
    RECEIVED,
    PROCESSING,
    PROCESSED,
    FAILED_RETRYABLE,
    DEAD_LETTER
}

