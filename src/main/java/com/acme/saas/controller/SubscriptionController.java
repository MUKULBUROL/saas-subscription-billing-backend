package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.CancelSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ChangePlanRequest;
import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.ReactivateSubscriptionRequest;
import com.acme.saas.dto.ApiDtos.SubscriptionChangeResponse;
import com.acme.saas.dto.ApiDtos.SubscriptionHistoryResponse;
import com.acme.saas.dto.ApiDtos.SubscriptionResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.SubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Subscriptions", description = "Subscription lifecycle, plan changes, cancellation, and history")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new organization subscription (supports Idempotency-Key)")
    public SubscriptionResponse create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateSubscriptionRequest request) {
        return subscriptionService.createSubscription(user.userId(), request, idempotencyKey);
    }

    @GetMapping("/subscriptions/{id}")
    @Operation(summary = "Get subscription details")
    public SubscriptionResponse get(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return subscriptionService.getSubscription(id, user.userId());
    }

    @GetMapping("/orgs/{orgId}/subscriptions")
    @Operation(summary = "List subscriptions for an organization")
    public PageResponse<SubscriptionResponse> listByOrg(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) SubscriptionStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return subscriptionService.listOrganizationSubscriptions(
                orgId,
                user.userId(),
                status,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by("createdAt").descending()));
    }

    @PostMapping("/subscriptions/{id}/change-plan")
    @Operation(summary = "Change subscription plan, seats, or billing cycle with BigDecimal proration")
    public SubscriptionChangeResponse changePlan(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ChangePlanRequest request) {
        return subscriptionService.changePlan(id, user.userId(), request);
    }

    @PostMapping("/subscriptions/{id}/cancel")
    @Operation(summary = "Cancel a subscription immediately or at period end")
    public SubscriptionResponse cancel(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) CancelSubscriptionRequest request) {
        return subscriptionService.cancelSubscription(id, user.userId(), request);
    }

    @PostMapping("/subscriptions/{id}/reactivate")
    @Operation(summary = "Reactivate a cancelled or cancel-scheduled subscription")
    public SubscriptionResponse reactivate(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) ReactivateSubscriptionRequest request) {
        return subscriptionService.reactivateSubscription(id, user.userId(), request);
    }

    @GetMapping("/subscriptions/{id}/history")
    @Operation(summary = "Get subscription lifecycle audit history")
    public PageResponse<SubscriptionHistoryResponse> history(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return subscriptionService.getHistory(
                id,
                user.userId(),
                PageRequest.of(Math.max(page, 0), safeSize));
    }
}
