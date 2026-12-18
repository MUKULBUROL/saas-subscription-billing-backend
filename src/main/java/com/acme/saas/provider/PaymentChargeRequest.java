package com.acme.saas.provider;

import java.util.UUID;

public record PaymentChargeRequest(
        UUID invoiceId,
        UUID organizationId,
        int amountCents,
        String currency,
        String paymentMethodId,
        String idempotencyKey,
        String preferredProviderRef) {}

