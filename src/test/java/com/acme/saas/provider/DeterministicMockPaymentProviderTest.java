package com.acme.saas.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.PaymentStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeterministicMockPaymentProviderTest {

    private final DeterministicMockPaymentProvider provider = new DeterministicMockPaymentProvider();

    @Test
    void charge_returnsDeterministicOutcomesByPaymentMethodToken() {
        UUID invId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();

        PaymentChargeResult ok1 = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", "pm_card_visa", "idem-1", null));
        PaymentChargeResult ok2 = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", "pm_card_visa", "idem-1", null));
        assertEquals(PaymentStatus.SUCCEEDED, ok1.status());
        assertEquals(ok1.providerRef(), ok2.providerRef());

        PaymentChargeResult declined = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", "pm_decline_test", "idem-2", null));
        assertEquals(PaymentStatus.DECLINED, declined.status());
        assertEquals("CARD_DECLINED", declined.failureCode());

        PaymentChargeResult failed = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", "pm_fail_gw", "idem-3", null));
        assertEquals(PaymentStatus.FAILED, failed.status());
        assertEquals("GATEWAY_ERROR", failed.failureCode());

        PaymentChargeResult pending = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", "pm_pending_ach", "idem-4", null));
        assertEquals(PaymentStatus.PENDING, pending.status());
        assertNull(pending.failureCode());

        PaymentChargeResult missing = provider.charge(new PaymentChargeRequest(
                invId, orgId, 9900, "USD", null, "idem-5", null));
        assertEquals(PaymentStatus.FAILED, missing.status());
        assertEquals("MISSING_PAYMENT_METHOD", missing.failureCode());
    }

    @Test
    void charge_rejectsRawCardNumbers() {
        assertThrows(BusinessValidationException.class, () -> provider.charge(new PaymentChargeRequest(
                UUID.randomUUID(), UUID.randomUUID(), 5000, "USD", "4111-1111-1111-1111", "idem-raw", null)));
    }
}

