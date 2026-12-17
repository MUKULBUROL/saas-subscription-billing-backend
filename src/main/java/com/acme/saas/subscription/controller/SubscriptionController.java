package com.acme.saas.subscription.controller;

import com.acme.saas.subscription.model.PlanTier;
import com.acme.saas.subscription.model.Subscription;
import com.acme.saas.subscription.service.SubscriptionService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/subscriptions")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Subscription create(
            @RequestParam UUID customerId,
            @RequestParam PlanTier planTier,
            @RequestParam(required = false) String paymentMethodId) {
        return subscriptionService.createSubscription(customerId, planTier, paymentMethodId);
    }

    @PostMapping("/{id}/cancel")
    public Subscription cancel(@PathVariable UUID id) {
        return subscriptionService.cancelSubscription(id);
    }
}
