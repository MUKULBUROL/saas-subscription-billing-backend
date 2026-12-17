package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.OrgMembershipRepository;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.SubscriptionRepository;
import org.junit.jupiter.api.Test;

class BillingServiceTest {

    @Test
    void calculatePlanChargeCents_monthlyBaseAndTax() {
        BillingService service = new BillingService(
                mock(InvoiceRepository.class),
                mock(PaymentRecordRepository.class),
                mock(SubscriptionRepository.class),
                mock(OrgMembershipRepository.class));

        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setMonthlyPriceCents(10000);
        plan.setAnnualPriceCents(100000);

        int total = service.calculatePlanChargeCents(plan, BillingCycle.MONTHLY, 5);
        assertEquals(10800, total);
    }
}
