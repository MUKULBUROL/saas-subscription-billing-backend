package com.acme.saas.provider;

import com.acme.saas.model.PaymentStatus;

public record PaymentChargeResult(
        PaymentStatus status,
        String providerRef,
        String failureCode,
        String failureReason) {}

