package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.UpgradeSubscriptionRequest;
import com.acme.saas.model.Subscription;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.SubscriptionService;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateSubscriptionRequest request) {
        return subscriptionService.createSubscription(user.userId(), request);
    }

    @GetMapping("/{id}")
    public Subscription get(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return subscriptionService.getSubscription(id, user.userId());
    }

    @PostMapping("/{id}/cancel")
    public Subscription cancel(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return subscriptionService.cancelSubscription(id, user.userId());
    }

    @PostMapping("/{id}/upgrade")
    public Map<String, Object> upgrade(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpgradeSubscriptionRequest request) {
        int proratedChargeCents = subscriptionService.upgradePlan(id, user.userId(), request);
        return Map.of("subscriptionId", id, "proratedChargeCents", proratedChargeCents);
    }
}
