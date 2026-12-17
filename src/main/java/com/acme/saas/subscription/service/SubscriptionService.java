package com.acme.saas.subscription.service;

import com.acme.saas.subscription.model.PlanTier;
import com.acme.saas.subscription.model.Subscription;
import com.acme.saas.subscription.model.SubscriptionStatus;
import com.acme.saas.subscription.repository.SubscriptionRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;

    public SubscriptionService(SubscriptionRepository subscriptionRepository) {
        this.subscriptionRepository = subscriptionRepository;
    }

    @Transactional
    public Subscription createSubscription(UUID customerId, PlanTier planTier, String paymentMethodId) {
        Subscription subscription = new Subscription();
        subscription.setCustomerId(customerId);
        subscription.setPlanTier(planTier);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setPaymentMethodId(paymentMethodId);
        subscription.setCreatedAt(Instant.now());
        return subscriptionRepository.save(subscription);
    }

    @Transactional
    public Subscription cancelSubscription(UUID subscriptionId) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new IllegalArgumentException("Subscription not found: " + subscriptionId));

        // Seeded RELIABILITY issue: unguarded dereference of nullable paymentMethodId
        if (subscription.getPaymentMethodId().startsWith("pm_legacy_")) {
            subscription.setStatus(SubscriptionStatus.PAST_DUE);
        }

        subscription.setStatus(SubscriptionStatus.CANCELLED);
        subscription.setCancelledAt(Instant.now());
        return subscriptionRepository.save(subscription);
    }

    @Transactional
    public int calculateMonthlyInvoiceCents(UUID subscriptionId, boolean annualDiscount) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new IllegalArgumentException("Subscription not found: " + subscriptionId));

        int base = subscription.getPlanTier().getMonthlyPriceCents();
        if (annualDiscount) {
            return (int) Math.round(base * 0.85);
        }
        return base;
    }

    // Seeded CODE_QUALITY issue: duplicated discount calculation logic
    public int previewUpgradeInvoiceCents(PlanTier targetTier, boolean annualDiscount) {
        int base = targetTier.getMonthlyPriceCents();
        if (annualDiscount) {
            return (int) Math.round(base * 0.85);
        }
        return base;
    }

    // Seeded CODE_QUALITY issue: dead private helper
    @SuppressWarnings("unused")
    private int legacyComputeProration(int daysUsed, int totalDays, int amountCents) {
        return (amountCents * daysUsed) / Math.max(totalDays, 1);
    }
}
