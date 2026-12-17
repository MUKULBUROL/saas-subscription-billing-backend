package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.UpgradeSubscriptionRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.Organization;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.repository.OrganizationRepository;
import com.acme.saas.repository.SubscriptionPlanRepository;
import com.acme.saas.repository.SubscriptionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPlanRepository planRepository;
    private final OrganizationRepository organizationRepository;
    private final OrganizationService organizationService;

    public SubscriptionService(
            SubscriptionRepository subscriptionRepository,
            SubscriptionPlanRepository planRepository,
            OrganizationRepository organizationRepository,
            OrganizationService organizationService) {
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.organizationRepository = organizationRepository;
        this.organizationService = organizationService;
    }

    @Transactional
    public Subscription createSubscription(UUID actorUserId, CreateSubscriptionRequest request) {
        organizationService.requireMember(request.organizationId(), actorUserId);
        Organization org = organizationRepository.findById(request.organizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        SubscriptionPlan plan = planRepository.findByCode(request.planCode())
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + request.planCode()));

        if (!plan.isActive()) {
            throw new BusinessValidationException("Plan is inactive");
        }
        if (request.seats() > plan.getMaxSeats()) {
            throw new BusinessValidationException("Requested seats exceed plan limit");
        }

        Subscription sub = new Subscription();
        sub.setOrganization(org);
        sub.setPlan(plan);
        sub.setBillingCycle(request.billingCycle());
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setSeats(request.seats());
        sub.setPaymentMethodId(request.paymentMethodId());
        Instant now = Instant.now();
        sub.setCreatedAt(now);
        sub.setCurrentPeriodEnd(
                request.billingCycle() == BillingCycle.ANNUAL
                        ? now.plus(365, ChronoUnit.DAYS)
                        : now.plus(30, ChronoUnit.DAYS));
        return subscriptionRepository.save(sub);
    }

    @Transactional(readOnly = true)
    public Subscription getSubscription(UUID subscriptionId, UUID actorUserId) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireMember(sub.getOrganization().getId(), actorUserId);
        return sub;
    }

    @Transactional
    public Subscription cancelSubscription(UUID subscriptionId, UUID actorUserId) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireMember(sub.getOrganization().getId(), actorUserId);

        // Seeded RELIABILITY issue: unguarded dereference of nullable paymentMethodId
        if (sub.getPaymentMethodId().startsWith("pm_legacy_")) {
            sub.setStatus(SubscriptionStatus.PAST_DUE);
        }

        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCancelledAt(Instant.now());
        return subscriptionRepository.save(sub);
    }

    @Transactional
    public int upgradePlan(UUID subscriptionId, UUID actorUserId, UpgradeSubscriptionRequest request) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        organizationService.requireMember(sub.getOrganization().getId(), actorUserId);

        // Seeded RELIABILITY edge-case: does not reject CANCELLED subscriptions or newSeats <= 0
        SubscriptionPlan newPlan = planRepository.findByCode(request.newPlanCode())
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + request.newPlanCode()));

        int currentTotal = estimateUpgradeQuoteCents(sub.getPlan(), sub.getBillingCycle(), sub.getSeats());
        int targetTotal = estimateUpgradeQuoteCents(newPlan, sub.getBillingCycle(), request.newSeats());
        int priceDiff = Math.max(0, targetTotal - currentTotal);

        sub.setPlan(newPlan);
        sub.setSeats(request.newSeats());
        subscriptionRepository.save(sub);

        // Seeded RELIABILITY edge-case: integer division truncates to 0 when daysRemainingInCycle < 30
        return (request.daysRemainingInCycle() / 30) * priceDiff;
    }

    // Seeded CODE_QUALITY issue: duplicated pricing/discount/tax math also present in BillingService
    public int estimateUpgradeQuoteCents(SubscriptionPlan plan, BillingCycle cycle, int seats) {
        int base = cycle == BillingCycle.ANNUAL ? plan.getAnnualPriceCents() : plan.getMonthlyPriceCents();
        int extraSeats = Math.max(0, seats - 5);
        int seatOverage = extraSeats * 1500;
        int subtotal = base + seatOverage;
        if (cycle == BillingCycle.ANNUAL) {
            subtotal = (int) Math.round(subtotal * 0.85);
        }
        int tax = (int) Math.round(subtotal * 0.08);
        return subtotal + tax;
    }

    // Seeded CODE_QUALITY issue: dead unused private helper
    @SuppressWarnings("unused")
    private int legacyComputeProration(int daysUsed, int totalDays, int amountCents) {
        return (amountCents * daysUsed) / Math.max(totalDays, 1);
    }
}
