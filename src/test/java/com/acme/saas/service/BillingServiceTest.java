package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.saas.dto.ApiDtos.InvoiceResponse;
import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.dto.ApiDtos.PaymentRecordResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.Organization;
import com.acme.saas.model.PaymentRecord;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.provider.DeterministicMockPaymentProvider;
import com.acme.saas.repository.InvoiceLineItemRepository;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.SubscriptionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BillingServiceTest {

    private InvoiceRepository invoiceRepo;
    private InvoiceLineItemRepository lineItemRepo;
    private PaymentRecordRepository paymentRepo;
    private SubscriptionRepository subRepo;
    private OrganizationService orgService;
    private SubscriptionService subService;
    private IdempotencyService idempotencyService;
    private BillingService service;

    @BeforeEach
    void setUp() {
        invoiceRepo = mock(InvoiceRepository.class);
        lineItemRepo = mock(InvoiceLineItemRepository.class);
        paymentRepo = mock(PaymentRecordRepository.class);
        subRepo = mock(SubscriptionRepository.class);
        orgService = mock(OrganizationService.class);
        subService = mock(SubscriptionService.class);
        idempotencyService = mock(IdempotencyService.class);
        service = new BillingService(
                invoiceRepo,
                lineItemRepo,
                paymentRepo,
                subRepo,
                orgService,
                subService,
                new PricingCalculator(),
                new DeterministicMockPaymentProvider(),
                idempotencyService);
    }

    @Test
    void processRenewal_marksPastDueWhenPaymentMethodMissing() {
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();

        Organization org = new Organization();
        org.setId(orgId);
        org.setTaxRateBps(800);
        org.setInvoicePrefix("INV");

        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode("starter");
        plan.setName("Starter");
        plan.setMonthlyPriceCents(10000);
        plan.setIncludedSeats(5);
        plan.setExtraSeatPriceCents(1500);
        plan.setMaxSeats(10);

        Subscription sub = new Subscription();
        sub.setId(subId);
        sub.setOrganization(org);
        sub.setPlan(plan);
        sub.setBillingCycle(BillingCycle.MONTHLY);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setSeats(3);
        sub.setCurrency("USD");
        sub.setPaymentMethodId(null);
        sub.setCurrentPeriodEnd(Instant.now());

        when(subRepo.findById(subId)).thenReturn(Optional.of(sub));
        when(subService.addCyclePeriod(any(), any())).thenReturn(Instant.now().plus(30, ChronoUnit.DAYS));
        when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            if (i.getId() == null) {
                i.setId(UUID.randomUUID());
            }
            return i;
        });
        when(invoiceRepo.findById(any())).thenAnswer(inv -> {
            Invoice i = new Invoice();
            i.setId(inv.getArgument(0));
            i.setInvoiceNumber("INV-202612-TEST0001");
            i.setOrganization(org);
            i.setSubscription(sub);
            i.setCurrency("USD");
            i.setAmountCents(10800);
            i.setSubtotalCents(10000);
            i.setTaxCents(800);
            i.setStatus(InvoiceStatus.FAILED);
            return Optional.of(i);
        });
        when(lineItemRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepo.save(any(PaymentRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        InvoiceResponse result = service.issueRenewalInvoice(subId, userId, false, true, null);
        assertEquals(InvoiceStatus.FAILED, result.status());
        assertEquals(SubscriptionStatus.PAST_DUE, sub.getStatus());
    }

    @Test
    void payInvoice_rejectsPaidOrVoidAndHandlesDeclinedAndSucceeded() {
        UUID invoiceId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Organization org = new Organization();
        org.setId(orgId);
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode("growth");
        Subscription sub = new Subscription();
        sub.setId(UUID.randomUUID());
        sub.setOrganization(org);
        sub.setPlan(plan);
        sub.setStatus(SubscriptionStatus.ACTIVE);

        Invoice invoice = new Invoice();
        invoice.setId(invoiceId);
        invoice.setInvoiceNumber("INV-202612-0001");
        invoice.setOrganization(org);
        invoice.setSubscription(sub);
        invoice.setCurrency("USD");
        invoice.setAmountCents(10800);
        invoice.setStatus(InvoiceStatus.PAID);

        when(invoiceRepo.findById(invoiceId)).thenReturn(Optional.of(invoice));
        when(idempotencyService.findExisting(any(), any(), any())).thenReturn(Optional.empty());

        assertThrows(ConflictException.class,
                () -> service.payInvoice(invoiceId, userId, new PayInvoiceRequest("pm_ok", null), null));

        invoice.setStatus(InvoiceStatus.VOID);
        assertThrows(ConflictException.class,
                () -> service.payInvoice(invoiceId, userId, new PayInvoiceRequest("pm_ok", null), null));

        invoice.setStatus(InvoiceStatus.OPEN);
        when(paymentRepo.findByInvoiceIdOrderByCreatedAtDesc(invoiceId)).thenReturn(List.of());
        when(paymentRepo.save(any(PaymentRecord.class))).thenAnswer(inv -> {
            PaymentRecord pr = inv.getArgument(0);
            pr.setId(UUID.randomUUID());
            return pr;
        });

        PaymentRecordResponse declined = service.payInvoice(
                invoiceId, userId, new PayInvoiceRequest("pm_decline_1", null), "idem-decl");
        assertEquals(PaymentStatus.DECLINED, declined.status());
        assertEquals(InvoiceStatus.FAILED, invoice.getStatus());

        PaymentRecordResponse paid = service.payInvoice(
                invoiceId, userId, new PayInvoiceRequest("pm_ok", "ch_manual_1"), "idem-ok");
        assertEquals(PaymentStatus.SUCCEEDED, paid.status());
        assertEquals("ch_manual_1", paid.providerRef());
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
    }

    @Test
    void voidInvoice_rejectsPaidInvoice() {
        UUID invoiceId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        Organization org = new Organization();
        org.setId(orgId);

        Invoice invoice = new Invoice();
        invoice.setId(invoiceId);
        invoice.setOrganization(org);
        invoice.setStatus(InvoiceStatus.PAID);

        when(invoiceRepo.findById(invoiceId)).thenReturn(Optional.of(invoice));
        assertThrows(ConflictException.class, () -> service.voidInvoice(invoiceId, UUID.randomUUID()));

        invoice.setStatus(InvoiceStatus.VOID);
        assertThrows(BusinessValidationException.class, () -> service.voidInvoice(invoiceId, UUID.randomUUID()));
    }
}
