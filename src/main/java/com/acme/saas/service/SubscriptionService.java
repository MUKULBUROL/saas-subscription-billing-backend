package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.CancelSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ChangePlanRequest;
import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ReactivateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.SubscriptionChangeResponse;
import com.acme.saas.dto.ApiDtos.SubscriptionHistoryResponse;
import com.acme.saas.dto.ApiDtos.SubscriptionResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.InvoiceItemType;
import com.acme.saas.model.InvoiceLineItem;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.Organization;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionHistory;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.repository.InvoiceLineItemRepository;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.SubscriptionHistoryRepository;
import com.acme.saas.repository.SubscriptionPlanRepository;
import com.acme.saas.repository.SubscriptionRepository;
import com.acme.saas.service.PricingCalculator.PricingBreakdown;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionService {

    private static final Map<SubscriptionStatus, Set<SubscriptionStatus>> VALID_TRANSITIONS =
            new EnumMap<>(SubscriptionStatus.class);

    static {
        VALID_TRANSITIONS.put(
                SubscriptionStatus.TRIALING,
                EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE, SubscriptionStatus.CANCELLED));
        VALID_TRANSITIONS.put(
                SubscriptionStatus.ACTIVE,
                EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE, SubscriptionStatus.CANCELLED));
        VALID_TRANSITIONS.put(
                SubscriptionStatus.PAST_DUE,
                EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED));
        VALID_TRANSITIONS.put(
                SubscriptionStatus.CANCELLED,
                EnumSet.of(SubscriptionStatus.ACTIVE));
    }

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPlanRepository planRepository;
    private final SubscriptionHistoryRepository historyRepository;
    private final OrganizationService organizationService;
    private final PricingCalculator pricingCalculator;
    private final IdempotencyService idempotencyService;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceLineItemRepository lineItemRepository;

    public SubscriptionService(
            SubscriptionRepository subscriptionRepository,
            SubscriptionPlanRepository planRepository,
            SubscriptionHistoryRepository historyRepository,
            OrganizationService organizationService,
            PricingCalculator pricingCalculator,
            IdempotencyService idempotencyService,
            InvoiceRepository invoiceRepository,
            InvoiceLineItemRepository lineItemRepository) {
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.historyRepository = historyRepository;
        this.organizationService = organizationService;
        this.pricingCalculator = pricingCalculator;
        this.idempotencyService = idempotencyService;
        this.invoiceRepository = invoiceRepository;
        this.lineItemRepository = lineItemRepository;
    }

    @Transactional
    public SubscriptionResponse createSubscription(
            UUID actorUserId,
            CreateSubscriptionRequest request,
            String idempotencyKey) {
        organizationService.requireAdminOrOwner(request.organizationId(), actorUserId);
        Organization org = organizationService.requireActiveOrganization(request.organizationId());

        String canonicalPayload = request.organizationId() + "|" + request.planCode().trim().toLowerCase(Locale.ROOT)
                + "|" + request.billingCycle() + "|" + request.seats() + "|" + request.startTrial();

        var existingIdem = idempotencyService.findExisting("SUB_CREATE", idempotencyKey, canonicalPayload);
        if (existingIdem.isPresent() && existingIdem.get().getResourceId() != null) {
            Subscription existingSub = subscriptionRepository.findById(existingIdem.get().getResourceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
            return toResponse(existingSub);
        }

        Optional<Subscription> activeExisting = subscriptionRepository
                .findFirstByOrganizationIdAndStatusInOrderByCreatedAtDesc(
                        org.getId(),
                        List.of(SubscriptionStatus.TRIALING, SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE));
        if (activeExisting.isPresent()) {
            throw new ConflictException(
                    "Organization already has an active or past-due subscription; change plan instead");
        }

        SubscriptionPlan plan = planRepository.findByCode(request.planCode().trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + request.planCode()));

        if (!plan.isActive()) {
            throw new BusinessValidationException("Plan is inactive");
        }
        if (request.seats() < 1 || request.seats() > plan.getMaxSeats()) {
            throw new BusinessValidationException("Requested seats outside plan limits");
        }

        Instant now = Instant.now();
        boolean useTrial = (Boolean.TRUE.equals(request.startTrial())
                || (request.startTrial() == null && plan.getTrialDays() > 0))
                && plan.getTrialDays() > 0;
        if (Boolean.TRUE.equals(request.startTrial()) && plan.getTrialDays() <= 0) {
            throw new BusinessValidationException("Selected plan does not offer a trial period");
        }

        Subscription sub = new Subscription();
        sub.setOrganization(org);
        sub.setPlan(plan);
        sub.setBillingCycle(request.billingCycle());
        sub.setSeats(request.seats());
        sub.setPaymentMethodId(trimOrNull(request.paymentMethodId()));
        sub.setCurrency(plan.getCurrency());
        sub.setCreatedAt(now);
        sub.setUpdatedAt(now);
        sub.setCurrentPeriodStart(now);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            sub.setIdempotencyKey(idempotencyKey.trim());
        }

        if (useTrial) {
            Instant trialEnd = now.plus(plan.getTrialDays(), ChronoUnit.DAYS);
            sub.setStatus(SubscriptionStatus.TRIALING);
            sub.setTrialEndsAt(trialEnd);
            sub.setCurrentPeriodEnd(trialEnd);
        } else {
            sub.setStatus(SubscriptionStatus.ACTIVE);
            sub.setCurrentPeriodEnd(addCyclePeriod(now, request.billingCycle()));
        }

        Subscription saved = subscriptionRepository.save(sub);
        recordHistory(saved, null, saved.getStatus(), null, plan, null, saved.getSeats(),
                "CREATED", useTrial ? "Started trial subscription" : "Started active subscription", actorUserId);

        idempotencyService.saveRecord("SUB_CREATE", idempotencyKey, canonicalPayload, saved.getId(), 201, null);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public SubscriptionResponse getSubscription(UUID subscriptionId, UUID actorUserId) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireMember(sub.getOrganization().getId(), actorUserId);
        return toResponse(sub);
    }

    @Transactional(readOnly = true)
    public PageResponse<SubscriptionResponse> listOrganizationSubscriptions(
            UUID orgId,
            UUID actorUserId,
            SubscriptionStatus status,
            Pageable pageable) {
        organizationService.requireMember(orgId, actorUserId);
        Page<Subscription> page = status != null
                ? subscriptionRepository.findByOrganizationIdAndStatus(orgId, status, pageable)
                : subscriptionRepository.findByOrganizationId(orgId, pageable);
        return PageResponse.from(page.map(this::toResponse));
    }

    @Transactional
    public SubscriptionChangeResponse changePlan(
            UUID subscriptionId,
            UUID actorUserId,
            ChangePlanRequest request) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireAdminOrOwner(sub.getOrganization().getId(), actorUserId);

        if (sub.getStatus() == SubscriptionStatus.CANCELLED) {
            throw new BusinessValidationException("Cannot change plan on a cancelled subscription");
        }
        SubscriptionPlan newPlan = planRepository.findByCode(request.newPlanCode().trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + request.newPlanCode()));
        if (!newPlan.isActive()) {
            throw new BusinessValidationException("Target plan is inactive");
        }
        if (request.newSeats() < 1 || request.newSeats() > newPlan.getMaxSeats()) {
            throw new BusinessValidationException("Requested seats exceed target plan limit");
        }

        SubscriptionPlan previousPlan = sub.getPlan();
        int previousSeats = sub.getSeats();
        BillingCycle targetCycle = request.newBillingCycle() != null
                ? request.newBillingCycle() : sub.getBillingCycle();

        int taxRateBps = sub.getOrganization().getTaxRateBps();
        PricingBreakdown currentBreakdown = pricingCalculator.calculateCharge(
                previousPlan, sub.getBillingCycle(), previousSeats, false, taxRateBps);
        PricingBreakdown targetBreakdown = pricingCalculator.calculateCharge(
                newPlan, targetCycle, request.newSeats(), false, taxRateBps);

        int cycleDays = targetCycle == BillingCycle.ANNUAL ? 365 : 30;
        Instant now = Instant.now();
        int daysRemaining = request.daysRemainingInCycle() != null
                ? request.daysRemainingInCycle()
                : computeDaysRemaining(sub.getCurrentPeriodEnd(), now, cycleDays);

        int proratedCharge = sub.getStatus() == SubscriptionStatus.TRIALING
                ? 0
                : pricingCalculator.calculateProratedDifference(
                        currentBreakdown.totalCents(), targetBreakdown.totalCents(), daysRemaining, cycleDays);

        sub.setPlan(newPlan);
        sub.setSeats(request.newSeats());
        sub.setBillingCycle(targetCycle);
        sub.setCurrency(newPlan.getCurrency());
        sub.setUpdatedAt(now);
        Subscription saved = subscriptionRepository.save(sub);

        UUID invoiceId = null;
        if (proratedCharge > 0) {
            Invoice prorationInvoice = createProrationInvoice(saved, newPlan, proratedCharge, daysRemaining, now);
            invoiceId = prorationInvoice.getId();
        }

        recordHistory(saved, saved.getStatus(), saved.getStatus(), previousPlan, newPlan,
                previousSeats, saved.getSeats(), "PLAN_CHANGED",
                "Changed plan from " + previousPlan.getCode() + " to " + newPlan.getCode(), actorUserId);

        return new SubscriptionChangeResponse(toResponse(saved), proratedCharge, saved.getCurrency(), invoiceId);
    }

    @Transactional
    public SubscriptionResponse cancelSubscription(
            UUID subscriptionId,
            UUID actorUserId,
            CancelSubscriptionRequest request) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireAdminOrOwner(sub.getOrganization().getId(), actorUserId);

        if (sub.getStatus() == SubscriptionStatus.CANCELLED) {
            throw new BusinessValidationException("Subscription is already cancelled");
        }

        Instant now = Instant.now();
        String reason = request != null && request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim() : "Customer requested cancellation";
        boolean atPeriodEnd = request != null && Boolean.TRUE.equals(request.cancelAtPeriodEnd());

        if (atPeriodEnd) {
            sub.setCancelAtPeriodEnd(true);
            sub.setUpdatedAt(now);
            Subscription saved = subscriptionRepository.save(sub);
            recordHistory(saved, saved.getStatus(), saved.getStatus(), saved.getPlan(), saved.getPlan(),
                    saved.getSeats(), saved.getSeats(), "CANCEL_SCHEDULED", reason, actorUserId);
            return toResponse(saved);
        }

        SubscriptionStatus fromStatus = sub.getStatus();
        validateTransition(fromStatus, SubscriptionStatus.CANCELLED);
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCancelAtPeriodEnd(false);
        sub.setCancelledAt(now);
        sub.setUpdatedAt(now);
        Subscription saved = subscriptionRepository.save(sub);

        recordHistory(saved, fromStatus, SubscriptionStatus.CANCELLED, saved.getPlan(), saved.getPlan(),
                saved.getSeats(), saved.getSeats(), "CANCELLED", reason, actorUserId);
        return toResponse(saved);
    }

    @Transactional
    public SubscriptionResponse reactivateSubscription(
            UUID subscriptionId,
            UUID actorUserId,
            ReactivateSubscriptionRequest request) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireAdminOrOwner(sub.getOrganization().getId(), actorUserId);

        if (!sub.getPlan().isActive()) {
            throw new BusinessValidationException("Cannot reactivate subscription on an inactive plan");
        }
        Instant now = Instant.now();

        if (request != null && request.paymentMethodId() != null && !request.paymentMethodId().isBlank()) {
            sub.setPaymentMethodId(request.paymentMethodId().trim());
        }

        if (sub.getStatus() != SubscriptionStatus.CANCELLED) {
            if (!sub.isCancelAtPeriodEnd()) {
                throw new BusinessValidationException("Subscription is already active");
            }
            sub.setCancelAtPeriodEnd(false);
            sub.setUpdatedAt(now);
            Subscription saved = subscriptionRepository.save(sub);
            recordHistory(saved, saved.getStatus(), saved.getStatus(), saved.getPlan(), saved.getPlan(),
                    saved.getSeats(), saved.getSeats(), "REACTIVATED", "Cleared scheduled cancellation", actorUserId);
            return toResponse(saved);
        }

        if (sub.getCurrentPeriodEnd().isBefore(now)) {
            throw new BusinessValidationException(
                    "Cancelled subscription period has already ended; create a new subscription");
        }

        validateTransition(SubscriptionStatus.CANCELLED, SubscriptionStatus.ACTIVE);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setCancelledAt(null);
        sub.setCancelAtPeriodEnd(false);
        sub.setUpdatedAt(now);
        Subscription saved = subscriptionRepository.save(sub);

        recordHistory(saved, SubscriptionStatus.CANCELLED, SubscriptionStatus.ACTIVE,
                saved.getPlan(), saved.getPlan(), saved.getSeats(), saved.getSeats(),
                "REACTIVATED", "Reactivated before period end", actorUserId);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<SubscriptionHistoryResponse> getHistory(
            UUID subscriptionId,
            UUID actorUserId,
            Pageable pageable) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireMember(sub.getOrganization().getId(), actorUserId);

        Page<SubscriptionHistory> page = historyRepository.findBySubscriptionIdOrderByCreatedAtDesc(
                subscriptionId, pageable);
        return PageResponse.from(page.map(h -> new SubscriptionHistoryResponse(
                h.getId(),
                h.getSubscription().getId(),
                h.getFromStatus(),
                h.getToStatus(),
                h.getFromPlan() != null ? h.getFromPlan().getCode() : null,
                h.getToPlan().getCode(),
                h.getFromSeats(),
                h.getToSeats(),
                h.getEventType(),
                h.getReason(),
                h.getActorUserId(),
                h.getCreatedAt())));
    }

    public void validateTransition(SubscriptionStatus from, SubscriptionStatus to) {
        Set<SubscriptionStatus> allowed = VALID_TRANSITIONS.getOrDefault(from, Set.of());
        if (!allowed.contains(to)) {
            throw new BusinessValidationException(
                    "Invalid subscription state transition from " + from + " to " + to);
        }
    }

    public void recordHistory(
            Subscription sub,
            SubscriptionStatus fromStatus,
            SubscriptionStatus toStatus,
            SubscriptionPlan fromPlan,
            SubscriptionPlan toPlan,
            Integer fromSeats,
            int toSeats,
            String eventType,
            String reason,
            UUID actorUserId) {
        SubscriptionHistory history = new SubscriptionHistory();
        history.setSubscription(sub);
        history.setOrganization(sub.getOrganization());
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setFromPlan(fromPlan);
        history.setToPlan(toPlan);
        history.setFromSeats(fromSeats);
        history.setToSeats(toSeats);
        history.setEventType(eventType);
        history.setReason(reason);
        history.setActorUserId(actorUserId);
        history.setCreatedAt(Instant.now());
        historyRepository.save(history);
    }

    public Instant addCyclePeriod(Instant start, BillingCycle cycle) {
        return cycle == BillingCycle.ANNUAL
                ? start.plus(365, ChronoUnit.DAYS)
                : start.plus(30, ChronoUnit.DAYS);
    }

    private int computeDaysRemaining(Instant periodEnd, Instant now, int cycleDays) {
        if (!periodEnd.isAfter(now)) {
            return 0;
        }
        long days = Duration.between(now, periodEnd).toDays();
        return (int) Math.min(cycleDays, Math.max(1, days));
    }

    private Invoice createProrationInvoice(
            Subscription sub,
            SubscriptionPlan newPlan,
            int proratedAmountCents,
            int daysRemaining,
            Instant now) {
        String datePart = DateTimeFormatter.ofPattern("yyyyMM")
                .withZone(ZoneOffset.UTC)
                .format(now);
        String prefix = sub.getOrganization().getInvoicePrefix();
        String invoiceNumber = prefix + "-" + datePart + "-"
                + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setOrganization(sub.getOrganization());
        invoice.setSubscription(sub);
        invoice.setCurrency(sub.getCurrency());
        invoice.setSubtotalCents(proratedAmountCents);
        invoice.setDiscountCents(0);
        invoice.setTaxCents(0);
        invoice.setAmountCents(proratedAmountCents);
        invoice.setStatus(InvoiceStatus.OPEN);
        invoice.setIssuedAt(now);
        invoice.setDueAt(now.plus(7, ChronoUnit.DAYS));
        invoice.setPeriodStart(now);
        invoice.setPeriodEnd(sub.getCurrentPeriodEnd());
        invoice.setNotes("Prorated upgrade charge to " + newPlan.getCode());
        invoice.setUpdatedAt(now);
        Invoice saved = invoiceRepository.save(invoice);

        InvoiceLineItem lineItem = new InvoiceLineItem();
        lineItem.setInvoice(saved);
        lineItem.setDescription("Prorated plan change to " + newPlan.getName()
                + " (" + daysRemaining + " days remaining)");
        lineItem.setItemType(InvoiceItemType.PRORATION);
        lineItem.setQuantity(1);
        lineItem.setUnitPriceCents(proratedAmountCents);
        lineItem.setAmountCents(proratedAmountCents);
        lineItem.setPlanCodeSnapshot(newPlan.getCode());
        lineItem.setCurrency(saved.getCurrency());
        lineItem.setCreatedAt(now);
        lineItemRepository.save(lineItem);

        return saved;
    }

    private String trimOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public SubscriptionResponse toResponse(Subscription sub) {
        return new SubscriptionResponse(
                sub.getId(),
                sub.getOrganization().getId(),
                sub.getPlan().getId(),
                sub.getPlan().getCode(),
                sub.getPlan().getName(),
                sub.getBillingCycle(),
                sub.getStatus(),
                sub.getSeats(),
                sub.getPaymentMethodId(),
                sub.getCurrency(),
                sub.getTrialEndsAt(),
                sub.getCurrentPeriodStart(),
                sub.getCurrentPeriodEnd(),
                sub.isCancelAtPeriodEnd(),
                sub.getCancelledAt(),
                sub.getCreatedAt(),
                sub.getUpdatedAt());
    }
}
