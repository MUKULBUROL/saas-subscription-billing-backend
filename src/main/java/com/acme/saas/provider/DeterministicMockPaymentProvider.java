package com.acme.saas.provider;

import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.PaymentStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class DeterministicMockPaymentProvider implements PaymentProvider {

    private static final Pattern RAW_CARD_DIGITS = Pattern.compile(".*\\d{13,19}.*");

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public PaymentChargeResult charge(PaymentChargeRequest request) {
        if (request.amountCents() < 0) {
            throw new BusinessValidationException("Charge amount cannot be negative");
        }
        String pm = request.paymentMethodId();
        if (pm == null || pm.isBlank()) {
            return new PaymentChargeResult(
                    PaymentStatus.FAILED,
                    null,
                    "MISSING_PAYMENT_METHOD",
                    "No payment method attached");
        }

        String normalized = pm.trim();
        String digitsOnly = normalized.replaceAll("[\\s-]", "");
        if (RAW_CARD_DIGITS.matcher(digitsOnly).matches()) {
            throw new BusinessValidationException(
                    "Raw payment card numbers are prohibited; provide a tokenized paymentMethodId");
        }

        String lower = normalized.toLowerCase(Locale.ROOT);
        String ref = resolveRef(request);

        if (lower.startsWith("pm_decline") || lower.startsWith("tok_decline")) {
            return new PaymentChargeResult(
                    PaymentStatus.DECLINED,
                    ref,
                    "CARD_DECLINED",
                    "Mock payment declined by issuer");
        }
        if (lower.startsWith("pm_fail") || lower.startsWith("tok_fail")) {
            return new PaymentChargeResult(
                    PaymentStatus.FAILED,
                    ref,
                    "GATEWAY_ERROR",
                    "Mock payment gateway error");
        }
        if (lower.startsWith("pm_pending") || lower.startsWith("tok_pending")) {
            return new PaymentChargeResult(
                    PaymentStatus.PENDING,
                    ref,
                    null,
                    null);
        }

        return new PaymentChargeResult(
                PaymentStatus.SUCCEEDED,
                ref,
                null,
                null);
    }

    private String resolveRef(PaymentChargeRequest request) {
        if (request.preferredProviderRef() != null && !request.preferredProviderRef().isBlank()) {
            return request.preferredProviderRef().trim();
        }
        String seed = request.invoiceId() + ":" + (request.idempotencyKey() != null ? request.idempotencyKey() : request.paymentMethodId());
        return "mock_ch_" + sha256Prefix(seed);
    }

    private String sha256Prefix(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 12);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}

