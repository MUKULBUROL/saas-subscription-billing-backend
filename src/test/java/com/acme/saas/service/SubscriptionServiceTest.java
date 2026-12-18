package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.saas.dto.ApiDtos.CancelSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ChangePlanRequest;
import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ReactivateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.SubscriptionChangeResponse;
import com.acme.saas.dto.ApiDtos.SubscriptionResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.OrgStatus;
import com.acme.saas.model.Organization;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.repository.InvoiceLineItemRepository;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.SubscriptionHistoryRepository;
import com.acme.saas.repository.SubscriptionPlanRepository;
import com.acme.saas.repository.SubscriptionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SubscriptionServiceTest {

    private SubscriptionRepository subRepo;
    private SubscriptionPlanRepository planRepo;
    private SubscriptionHistoryRepository historyRepo;
    private OrganizationService orgService;
    private IdempotencyService idempotencyService;
    private InvoiceRepository invoiceRepo;
    private InvoiceLineItemRepository lineItemRepo;
    private SubscriptionService service;

    @BeforeEach
    void setUp() {
        subRepo = mock(SubscriptionRepository.class);
        planRepo = mock(SubscriptionPlanRepository.class);
        historyRepo = mock(SubscriptionHistoryRepository.class);
        orgService = mock(OrganizationService.class);
        idempotencyService = mock(IdempotencyService.class);
        invoiceRepo = mock(InvoiceRepository.class);
        lineItemRepo = mock(InvoiceLineItemRepository.class);
        service = new SubscriptionService(
                subRepo,
                planRepo,
                historyRepo,
                orgService,
                new PricingCalculator(),
                idempotencyService,
                invoiceRepo,
                lineItemRepo);
    }

    @Test
    void createSubscription_setsTrialOrActiveAndPreventsDuplicates() {
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Organization org = buildOrg(orgId);
        SubscriptionPlan plan = buildPlan("growth", 9900, 99000, 20, 14);

        when(orgService.requireActiveOrganization(orgId)).thenReturn(org);
        when(idempotencyService.findExisting(any(), any(), any())).thenReturn(Optional.empty());
        when(subRepo.findFirstByOrganizationIdAndStatusInOrderByCreatedAtDesc(any(), any()))
                .thenReturn(Optional.empty());
        when(planRepo.findByCode("growth")).thenReturn(Optional.of(plan));
        when(subRepo.save(any(Subscription.class))).thenAnswer(inv -> {
            Subscription s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(UUID.randomUUID());
            }
            return s;
        });

        SubscriptionResponse created = service.createSubscription(
                userId,
                new CreateSubscriptionRequest(orgId, "growth", BillingCycle.MONTHLY, 5, "pm_123", true),
                "idem-sub-1");

        assertEquals(SubscriptionStatus.TRIALING, created.status());
        assertNotNull(created.trialEndsAt());

        when(subRepo.findFirstByOrganizationIdAndStatusInOrderByCreatedAtDesc(any(), any()))
                .thenReturn(Optional.of(new Subscription()));
        assertThrows(ConflictException.class, () -> service.createSubscription(
                userId,
                new CreateSubscriptionRequest(orgId, "growth", BillingCycle.MONTHLY, 5, "pm_123", false),
                null));
    }

    @Test
    void cancelAndReactivate_handleNullPaymentMethodAndRulesSafely() {
        UUID subId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Organization org = buildOrg(orgId);
        SubscriptionPlan plan = buildPlan("starter", 5000, 50000, 10, 0);

        Subscription sub = new Subscription();
        sub.setId(subId);
        sub.setOrganization(org);
        sub.setPlan(plan);
        sub.setBillingCycle(BillingCycle.MONTHLY);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setSeats(5);
        sub.setPaymentMethodId(null);
        sub.setCurrentPeriodStart(Instant.now().minus(5, ChronoUnit.DAYS));
        sub.setCurrentPeriodEnd(Instant.now().plus(25, ChronoUnit.DAYS));

        when(subRepo.findById(subId)).thenReturn(Optional.of(sub));
        when(subRepo.save(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));

        SubscriptionResponse cancelled = service.cancelSubscription(
                subId, userId, new CancelSubscriptionRequest(false, "No longer needed"));
        assertEquals(SubscriptionStatus.CANCELLED, cancelled.status());
        assertNotNull(cancelled.cancelledAt());

        assertThrows(BusinessValidationException.class,
                () -> service.cancelSubscription(subId, userId, null));

        SubscriptionResponse reactivated = service.reactivateSubscription(
                subId, userId, new ReactivateSubscriptionRequest("pm_new"));
        assertEquals(SubscriptionStatus.ACTIVE, reactivated.status());
        assertEquals("pm_new", reactivated.paymentMethodId());

        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCurrentPeriodEnd(Instant.now().minus(1, ChronoUnit.DAYS));
        assertThrows(BusinessValidationException.class,
                () -> service.reactivateSubscription(subId, userId, null));
    }

    @Test
    void changePlan_rejectsCancelledAndComputesNonZeroProration() {
        UUID subId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Organization org = buildOrg(orgId);
        SubscriptionPlan starter = buildPlan("starter", 5000, 50000, 10, 0);
        SubscriptionPlan scale = buildPlan("scale", 25000, 250000, 50, 0);

        Subscription sub = new Subscription();
        sub.setId(subId);
        sub.setOrganization(org);
        sub.setPlan(starter);
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setBillingCycle(BillingCycle.MONTHLY);
        sub.setSeats(5);
        sub.setCurrentPeriodStart(Instant.now());
        sub.setCurrentPeriodEnd(Instant.now().plus(30, ChronoUnit.DAYS));

        when(subRepo.findById(subId)).thenReturn(Optional.of(sub));
        assertThrows(BusinessValidationException.class,
                () -> service.changePlan(subId, userId, new ChangePlanRequest("scale", 5, null, 15)));

        sub.setStatus(SubscriptionStatus.ACTIVE);
        when(planRepo.findByCode("scale")).thenReturn(Optional.of(scale));
        when(subRepo.save(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));
        when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            i.setId(UUID.randomUUID());
            return i;
        });

        SubscriptionChangeResponse resp = service.changePlan(
                subId, userId, new ChangePlanRequest("scale", 5, null, 15));
        assertTrue(resp.proratedChargeCents() > 0);
        assertEquals(10800, resp.proratedChargeCents());
        assertNotNull(resp.invoiceId());
    }

    @Test
    void validateTransition_enforcesStateMachine() {
        service.validateTransition(SubscriptionStatus.TRIALING, SubscriptionStatus.ACTIVE);
        service.validateTransition(SubscriptionStatus.PAST_DUE, SubscriptionStatus.ACTIVE);
        assertThrows(BusinessValidationException.class,
                () -> service.validateTransition(SubscriptionStatus.CANCELLED, SubscriptionStatus.PAST_DUE));
        assertThrows(BusinessValidationException.class,
                () -> service.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionStatus.TRIALING));
    }

    private Organization buildOrg(UUID orgId) {
        Organization org = new Organization();
        org.setId(orgId);
        org.setName("Acme");
        org.setSlug("acme");
        org.setStatus(OrgStatus.ACTIVE);
        org.setDefaultCurrency("USD");
        org.setTaxRateBps(800);
        org.setInvoicePrefix("INV");
        return org;
    }

    private SubscriptionPlan buildPlan(String code, int monthly, int annual, int maxSeats, int trialDays) {
        SubscriptionPlan p = new SubscriptionPlan();
        p.setId(UUID.randomUUID());
        p.setCode(code);
        p.setName(code.toUpperCase());
        p.setMonthlyPriceCents(monthly);
        p.setAnnualPriceCents(annual);
        p.setIncludedSeats(5);
        p.setExtraSeatPriceCents(1500);
        p.setMaxSeats(maxSeats);
        p.setTrialDays(trialDays);
        p.setCurrency("USD");
        p.setActive(true);
        return p;
    }
}
