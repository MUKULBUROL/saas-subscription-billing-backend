package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.InvoiceLineItemResponse;
import com.acme.saas.dto.ApiDtos.InvoiceResponse;
import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.dto.ApiDtos.PaymentRecordResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.InvoiceItemType;
import com.acme.saas.model.InvoiceLineItem;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.PaymentRecord;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.provider.PaymentChargeRequest;
import com.acme.saas.provider.PaymentChargeResult;
import com.acme.saas.provider.PaymentProvider;
import com.acme.saas.repository.InvoiceLineItemRepository;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.SubscriptionRepository;
import com.acme.saas.service.PricingCalculator.PricingBreakdown;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BillingService {

    public static final int MAX_PAYMENT_ATTEMPTS = 4;

    private final InvoiceRepository invoiceRepository;
    private final InvoiceLineItemRepository lineItemRepository;
    private final PaymentRecordRepository paymentRecordRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final OrganizationService organizationService;
    private final SubscriptionService subscriptionService;
    private final PricingCalculator pricingCalculator;
    private final PaymentProvider paymentProvider;
    private final IdempotencyService idempotencyService;

    public BillingService(
            InvoiceRepository invoiceRepository,
            InvoiceLineItemRepository lineItemRepository,
            PaymentRecordRepository paymentRecordRepository,
            SubscriptionRepository subscriptionRepository,
            OrganizationService organizationService,
            SubscriptionService subscriptionService,
            PricingCalculator pricingCalculator,
            PaymentProvider paymentProvider,
            IdempotencyService idempotencyService) {
        this.invoiceRepository = invoiceRepository;
        this.lineItemRepository = lineItemRepository;
        this.paymentRecordRepository = paymentRecordRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.organizationService = organizationService;
        this.subscriptionService = subscriptionService;
        this.pricingCalculator = pricingCalculator;
        this.paymentProvider = paymentProvider;
        this.idempotencyService = idempotencyService;
    }

    @Transactional
    public InvoiceResponse issueRenewalInvoice(
            UUID subscriptionId,
            UUID actorUserId,
            boolean applyPromoDiscount,
            boolean autoCharge,
            String idempotencyKey) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireAdminOrOwner(sub.getOrganization().getId(), actorUserId);
        return issueRenewalInvoiceInternal(sub, applyPromoDiscount, autoCharge, idempotencyKey, actorUserId);
    }

    @Transactional
    public InvoiceResponse issueRenewalInvoiceInternal(
            Subscription sub,
            boolean applyPromoDiscount,
            boolean autoCharge,
            String idempotencyKey,
            UUID actorUserId) {
        validateRenewalEligibility(sub);

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<Invoice> existing = invoiceRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                return toInvoiceResponse(existing.get());
            }
        }

        PricingBreakdown breakdown = pricingCalculator.calculateCharge(
                sub.getPlan(),
                sub.getBillingCycle(),
                sub.getSeats(),
                applyPromoDiscount,
                sub.getOrganization().getTaxRateBps());

        Instant now = Instant.now();
        Instant newPeriodStart = sub.getCurrentPeriodEnd();
        Instant newPeriodEnd = subscriptionService.addCyclePeriod(newPeriodStart, sub.getBillingCycle());

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(generateInvoiceNumber(sub.getOrganization().getInvoicePrefix(), now));
        invoice.setOrganization(sub.getOrganization());
        invoice.setSubscription(sub);
        invoice.setCurrency(sub.getCurrency());
        invoice.setSubtotalCents(breakdown.netSubtotalCents());
        invoice.setDiscountCents(breakdown.discountCents());
        invoice.setTaxCents(breakdown.taxCents());
        invoice.setAmountCents(breakdown.totalCents());
        invoice.setStatus(InvoiceStatus.OPEN);
        invoice.setIssuedAt(now);
        invoice.setDueAt(now.plus(7, ChronoUnit.DAYS));
        invoice.setPeriodStart(newPeriodStart);
        invoice.setPeriodEnd(newPeriodEnd);
        invoice.setUpdatedAt(now);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            invoice.setIdempotencyKey(idempotencyKey.trim());
        }

        Invoice savedInvoice = invoiceRepository.save(invoice);
        List<InvoiceLineItem> savedItems = createLineItems(savedInvoice, sub, breakdown, now);

        if (autoCharge) {
            String chargeKey = idempotencyKey != null && !idempotencyKey.isBlank()
                    ? idempotencyKey.trim() + ":pay:1"
                    : "auto:" + savedInvoice.getId() + ":1";
            executeChargeOnInvoice(
                    savedInvoice,
                    sub.getPaymentMethodId(),
                    null,
                    chargeKey,
                    true,
                    actorUserId);
            savedInvoice = invoiceRepository.findById(savedInvoice.getId()).orElse(savedInvoice);
        }

        return toInvoiceResponse(savedInvoice, savedItems);
    }

    @Transactional
    public PaymentRecordResponse payInvoice(
            UUID invoiceId,
            UUID actorUserId,
            PayInvoiceRequest request,
            String idempotencyKey) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        organizationService.requireAdminOrOwner(invoice.getOrganization().getId(), actorUserId);

        String pmId = request != null && request.paymentMethodId() != null && !request.paymentMethodId().isBlank()
                ? request.paymentMethodId().trim()
                : invoice.getSubscription().getPaymentMethodId();
        String prefRef = request != null ? request.providerRef() : null;

        String canonicalPayload = invoiceId + "|" + (pmId == null ? "" : pmId) + "|" + (prefRef == null ? "" : prefRef);
        var existingIdem = idempotencyService.findExisting("INVOICE_PAY", idempotencyKey, canonicalPayload);
        if (existingIdem.isPresent() && existingIdem.get().getResourceId() != null) {
            PaymentRecord existingPayment = paymentRecordRepository.findById(existingIdem.get().getResourceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Payment record not found"));
            return toPaymentResponse(existingPayment);
        }

        PaymentRecord payment = executeChargeOnInvoice(
                invoice, pmId, prefRef, idempotencyKey, false, actorUserId);
        idempotencyService.saveRecord("INVOICE_PAY", idempotencyKey, canonicalPayload, payment.getId(), 200, null);
        return toPaymentResponse(payment);
    }

    @Transactional
    public PaymentRecordResponse retryInvoicePayment(
            UUID invoiceId,
            UUID actorUserId,
            String overridePaymentMethodId,
            String idempotencyKey) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        if (actorUserId != null) {
            organizationService.requireAdminOrOwner(invoice.getOrganization().getId(), actorUserId);
        }
        int existingAttempts = paymentRecordRepository.countByInvoiceId(invoiceId);
        if (existingAttempts >= MAX_PAYMENT_ATTEMPTS) {
            throw new BusinessValidationException("Maximum payment retry attempts reached for invoice");
        }
        String pmId = overridePaymentMethodId != null && !overridePaymentMethodId.isBlank()
                ? overridePaymentMethodId.trim()
                : invoice.getSubscription().getPaymentMethodId();

        PaymentRecord payment = executeChargeOnInvoice(invoice, pmId, null, idempotencyKey, false, actorUserId);
        return toPaymentResponse(payment);
    }

    @Transactional
    public InvoiceResponse voidInvoice(UUID invoiceId, UUID actorUserId) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        organizationService.requireAdminOrOwner(invoice.getOrganization().getId(), actorUserId);

        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new ConflictException("Paid invoices cannot be voided");
        }
        if (invoice.getStatus() == InvoiceStatus.VOID) {
            throw new BusinessValidationException("Invoice is already void");
        }

        invoice.setStatus(InvoiceStatus.VOID);
        invoice.setUpdatedAt(Instant.now());
        return toInvoiceResponse(invoiceRepository.save(invoice));
    }

    @Transactional(readOnly = true)
    public InvoiceResponse getInvoice(UUID invoiceId, UUID actorUserId) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        organizationService.requireMember(invoice.getOrganization().getId(), actorUserId);
        return toInvoiceResponse(invoice);
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceResponse> listInvoicesForOrg(
            UUID orgId,
            UUID actorUserId,
            InvoiceStatus status,
            Pageable pageable) {
        organizationService.requireMember(orgId, actorUserId);
        Page<Invoice> page = status != null
                ? invoiceRepository.findByOrganizationIdAndStatus(orgId, status, pageable)
                : invoiceRepository.findByOrganizationId(orgId, pageable);
        return PageResponse.from(page.map(this::toInvoiceResponse));
    }

    @Transactional(readOnly = true)
    public List<PaymentRecordResponse> listPaymentsForInvoice(UUID invoiceId, UUID actorUserId) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        organizationService.requireMember(invoice.getOrganization().getId(), actorUserId);
        return paymentRecordRepository.findByInvoiceIdOrderByCreatedAtDesc(invoiceId).stream()
                .map(this::toPaymentResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentRecordResponse> listPaymentsForOrg(
            UUID orgId,
            UUID actorUserId,
            Pageable pageable) {
        organizationService.requireMember(orgId, actorUserId);
        return PageResponse.from(
                paymentRecordRepository.findByOrganizationIdOrderByCreatedAtDesc(orgId, pageable)
                        .map(this::toPaymentResponse));
    }

    @Transactional
    public void applyWebhookPaymentSettlement(
            UUID invoiceId,
            UUID paymentRecordId,
            String providerRef,
            PaymentStatus targetStatus,
            String failureCode,
            String failureReason) {
        PaymentRecord payment = null;
        if (paymentRecordId != null) {
            payment = paymentRecordRepository.findById(paymentRecordId).orElse(null);
        }
        if (payment == null && providerRef != null && !providerRef.isBlank()) {
            payment = paymentRecordRepository.findByProviderRef(providerRef.trim()).orElse(null);
        }

        Invoice invoice;
        if (payment != null) {
            invoice = payment.getInvoice();
        } else if (invoiceId != null) {
            invoice = invoiceRepository.findById(invoiceId)
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice not found for webhook"));
        } else {
            throw new BusinessValidationException("Webhook event missing invoice/payment reference");
        }

        Instant now = Instant.now();
        if (payment == null) {
            payment = new PaymentRecord();
            payment.setInvoice(invoice);
            payment.setOrganization(invoice.getOrganization());
            payment.setPaymentMethodId(invoice.getSubscription().getPaymentMethodId());
            payment.setAmountCents(invoice.getAmountCents());
            payment.setCurrency(invoice.getCurrency());
            payment.setProviderRef(providerRef);
            payment.setAttemptNumber(paymentRecordRepository.countByInvoiceId(invoice.getId()) + 1);
            payment.setCreatedAt(now);
        }

        if (payment.getStatus() == PaymentStatus.SUCCEEDED && targetStatus == PaymentStatus.SUCCEEDED) {
            return; // Idempotent settlement
        }

        payment.setStatus(targetStatus);
        payment.setFailureCode(failureCode);
        payment.setFailureReason(failureReason);
        payment.setUpdatedAt(now);

        if (targetStatus == PaymentStatus.SUCCEEDED) {
            payment.setNextRetryAt(null);
            paymentRecordRepository.save(payment);
            markInvoicePaidAndAdvanceSubscription(invoice, false, null, now);
        } else if (targetStatus == PaymentStatus.DECLINED || targetStatus == PaymentStatus.FAILED) {
            if (payment.getAttemptNumber() < MAX_PAYMENT_ATTEMPTS) {
                payment.setNextRetryAt(now.plus(1, ChronoUnit.HOURS));
            }
            paymentRecordRepository.save(payment);
            markInvoiceFailedAndPastDue(invoice, null, now);
        } else {
            paymentRecordRepository.save(payment);
        }
    }

    private PaymentRecord executeChargeOnInvoice(
            Invoice invoice,
            String paymentMethodId,
            String preferredProviderRef,
            String idempotencyKey,
            boolean advancePeriodOnSuccess,
            UUID actorUserId) {
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new ConflictException("Invoice is already PAID");
        }
        if (invoice.getStatus() == InvoiceStatus.VOID) {
            throw new ConflictException("VOID invoice cannot be paid");
        }

        boolean alreadySucceeded = paymentRecordRepository.findByInvoiceIdOrderByCreatedAtDesc(invoice.getId())
                .stream()
                .anyMatch(p -> p.getStatus() == PaymentStatus.SUCCEEDED);
        if (alreadySucceeded) {
            throw new ConflictException("Invoice already has a succeeded payment");
        }

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<PaymentRecord> existingByKey = paymentRecordRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (existingByKey.isPresent()) {
                return existingByKey.get();
            }
        }

        int attemptNumber = paymentRecordRepository.countByInvoiceId(invoice.getId()) + 1;
        PaymentChargeResult result = paymentProvider.charge(new PaymentChargeRequest(
                invoice.getId(),
                invoice.getOrganization().getId(),
                invoice.getAmountCents(),
                invoice.getCurrency(),
                paymentMethodId,
                idempotencyKey,
                preferredProviderRef));

        Instant now = Instant.now();
        PaymentRecord payment = new PaymentRecord();
        payment.setInvoice(invoice);
        payment.setOrganization(invoice.getOrganization());
        payment.setPaymentMethodId(paymentMethodId);
        payment.setAmountCents(invoice.getAmountCents());
        payment.setCurrency(invoice.getCurrency());
        payment.setStatus(result.status());
        payment.setProviderRef(result.providerRef());
        payment.setFailureCode(result.failureCode());
        payment.setFailureReason(result.failureReason());
        payment.setAttemptNumber(attemptNumber);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            payment.setIdempotencyKey(idempotencyKey.trim());
        }

        if (result.status() == PaymentStatus.SUCCEEDED) {
            PaymentRecord savedPayment = paymentRecordRepository.save(payment);
            markInvoicePaidAndAdvanceSubscription(invoice, advancePeriodOnSuccess, actorUserId, now);
            return savedPayment;
        }

        if (result.status() == PaymentStatus.PENDING) {
            return paymentRecordRepository.save(payment);
        }

        // DECLINED or FAILED
        if (attemptNumber < MAX_PAYMENT_ATTEMPTS) {
            payment.setNextRetryAt(now.plus(1, ChronoUnit.HOURS));
        }
        PaymentRecord savedPayment = paymentRecordRepository.save(payment);
        markInvoiceFailedAndPastDue(invoice, actorUserId, now);
        return savedPayment;
    }

    private void markInvoicePaidAndAdvanceSubscription(
            Invoice invoice,
            boolean advancePeriod,
            UUID actorUserId,
            Instant now) {
        if (invoice.getStatus() != InvoiceStatus.PAID) {
            invoice.setStatus(InvoiceStatus.PAID);
            invoice.setPaidAt(now);
            invoice.setUpdatedAt(now);
            invoiceRepository.save(invoice);
        }

        Subscription sub = invoice.getSubscription();
        SubscriptionStatus prevStatus = sub.getStatus();
        boolean changed = false;

        if (advancePeriod && invoice.getPeriodStart() != null && invoice.getPeriodEnd() != null) {
            sub.setCurrentPeriodStart(invoice.getPeriodStart());
            sub.setCurrentPeriodEnd(invoice.getPeriodEnd());
            changed = true;
        }

        if (prevStatus == SubscriptionStatus.PAST_DUE || prevStatus == SubscriptionStatus.TRIALING) {
            subscriptionService.validateTransition(prevStatus, SubscriptionStatus.ACTIVE);
            sub.setStatus(SubscriptionStatus.ACTIVE);
            sub.setTrialEndsAt(null);
            changed = true;
        }

        if (changed) {
            sub.setUpdatedAt(now);
            subscriptionRepository.save(sub);
            if (prevStatus != sub.getStatus()) {
                subscriptionService.recordHistory(
                        sub, prevStatus, sub.getStatus(), sub.getPlan(), sub.getPlan(),
                        sub.getSeats(), sub.getSeats(), "PAYMENT_SUCCEEDED",
                        "Invoice " + invoice.getInvoiceNumber() + " paid", actorUserId);
            }
        }
    }

    private void markInvoiceFailedAndPastDue(Invoice invoice, UUID actorUserId, Instant now) {
        invoice.setStatus(InvoiceStatus.FAILED);
        invoice.setUpdatedAt(now);
        invoiceRepository.save(invoice);

        Subscription sub = invoice.getSubscription();
        SubscriptionStatus prevStatus = sub.getStatus();
        if (prevStatus == SubscriptionStatus.ACTIVE || prevStatus == SubscriptionStatus.TRIALING) {
            subscriptionService.validateTransition(prevStatus, SubscriptionStatus.PAST_DUE);
            sub.setStatus(SubscriptionStatus.PAST_DUE);
            sub.setUpdatedAt(now);
            subscriptionRepository.save(sub);
            subscriptionService.recordHistory(
                    sub, prevStatus, SubscriptionStatus.PAST_DUE, sub.getPlan(), sub.getPlan(),
                    sub.getSeats(), sub.getSeats(), "PAYMENT_FAILED",
                    "Payment failed for invoice " + invoice.getInvoiceNumber(), actorUserId);
        }
    }

    private void validateRenewalEligibility(Subscription sub) {
        if (sub.getStatus() == SubscriptionStatus.CANCELLED) {
            throw new BusinessValidationException("Cannot renew cancelled subscription");
        }
        if (sub.getSeats() < 1 || sub.getSeats() > sub.getPlan().getMaxSeats()) {
            throw new BusinessValidationException("Invalid seat count for renewal");
        }
    }

    private List<InvoiceLineItem> createLineItems(
            Invoice invoice,
            Subscription sub,
            PricingBreakdown breakdown,
            Instant now) {
        SubscriptionPlan plan = sub.getPlan();
        List<InvoiceLineItem> items = new ArrayList<>();

        items.add(buildLineItem(
                invoice,
                plan.getName() + " (" + sub.getBillingCycle() + " base plan)",
                InvoiceItemType.PLAN_BASE,
                1,
                breakdown.baseAmountCents(),
                breakdown.baseAmountCents(),
                plan.getCode(),
                now));

        if (breakdown.extraSeatsCount() > 0) {
            items.add(buildLineItem(
                    invoice,
                    "Additional seats (" + breakdown.extraSeatsCount() + " above included "
                            + plan.getIncludedSeats() + ")",
                    InvoiceItemType.EXTRA_SEATS,
                    breakdown.extraSeatsCount(),
                    plan.getExtraSeatPriceCents(),
                    breakdown.extraSeatsAmountCents(),
                    plan.getCode(),
                    now));
        }

        if (breakdown.discountCents() > 0) {
            items.add(buildLineItem(
                    invoice,
                    "Subscription & promotional discounts",
                    InvoiceItemType.DISCOUNT,
                    1,
                    -breakdown.discountCents(),
                    -breakdown.discountCents(),
                    plan.getCode(),
                    now));
        }

        if (breakdown.taxCents() > 0) {
            items.add(buildLineItem(
                    invoice,
                    "Estimated tax",
                    InvoiceItemType.TAX,
                    1,
                    breakdown.taxCents(),
                    breakdown.taxCents(),
                    plan.getCode(),
                    now));
        }

        return lineItemRepository.saveAll(items);
    }

    private InvoiceLineItem buildLineItem(
            Invoice invoice,
            String description,
            InvoiceItemType type,
            int qty,
            int unitPriceCents,
            int amountCents,
            String planCodeSnapshot,
            Instant now) {
        InvoiceLineItem item = new InvoiceLineItem();
        item.setInvoice(invoice);
        item.setDescription(description);
        item.setItemType(type);
        item.setQuantity(qty);
        item.setUnitPriceCents(unitPriceCents);
        item.setAmountCents(amountCents);
        item.setPlanCodeSnapshot(planCodeSnapshot);
        item.setCurrency(invoice.getCurrency());
        item.setCreatedAt(now);
        return item;
    }

    private String generateInvoiceNumber(String prefix, Instant now) {
        String month = DateTimeFormatter.ofPattern("yyyyMM").withZone(ZoneOffset.UTC).format(now);
        return prefix + "-" + month + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    public InvoiceResponse toInvoiceResponse(Invoice invoice) {
        List<InvoiceLineItem> items = lineItemRepository.findByInvoiceIdOrderByCreatedAtAsc(invoice.getId());
        return toInvoiceResponse(invoice, items);
    }

    private InvoiceResponse toInvoiceResponse(Invoice invoice, List<InvoiceLineItem> items) {
        List<InvoiceLineItemResponse> itemDtos = items.stream()
                .map(i -> new InvoiceLineItemResponse(
                        i.getId(),
                        i.getDescription(),
                        i.getItemType(),
                        i.getQuantity(),
                        i.getUnitPriceCents(),
                        i.getAmountCents(),
                        i.getPlanCodeSnapshot(),
                        i.getCurrency()))
                .toList();
        return new InvoiceResponse(
                invoice.getId(),
                invoice.getInvoiceNumber(),
                invoice.getOrganization().getId(),
                invoice.getSubscription().getId(),
                invoice.getCurrency(),
                invoice.getSubtotalCents(),
                invoice.getDiscountCents(),
                invoice.getTaxCents(),
                invoice.getAmountCents(),
                invoice.getStatus(),
                invoice.getIssuedAt(),
                invoice.getDueAt(),
                invoice.getPaidAt(),
                invoice.getPeriodStart(),
                invoice.getPeriodEnd(),
                invoice.getNotes(),
                itemDtos);
    }

    private PaymentRecordResponse toPaymentResponse(PaymentRecord p) {
        return new PaymentRecordResponse(
                p.getId(),
                p.getInvoice().getId(),
                p.getOrganization().getId(),
                p.getPaymentMethodId(),
                p.getAmountCents(),
                p.getCurrency(),
                p.getStatus(),
                p.getProviderRef(),
                p.getFailureCode(),
                p.getFailureReason(),
                p.getAttemptNumber(),
                p.getNextRetryAt(),
                p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
