package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.RecordUsageRequest;
import com.acme.saas.dto.ApiDtos.UsageRecordResponse;
import com.acme.saas.dto.ApiDtos.UsageSummaryResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.UsageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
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
@RequestMapping("/api/v1/orgs/{orgId}/usage")
@Tag(name = "Usage & Limits", description = "Metered usage recording, aggregation, and plan limit checks")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Record metered usage for an organization's active subscription")
    public UsageRecordResponse recordUsage(
            @PathVariable UUID orgId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody RecordUsageRequest request) {
        return usageService.recordUsage(orgId, user.userId(), request, idempotencyKey);
    }

    @GetMapping("/summary")
    @Operation(summary = "Get current billing period usage summary against plan limits")
    public UsageSummaryResponse getSummary(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return usageService.getUsageSummary(orgId, user.userId());
    }

    @GetMapping("/history")
    @Operation(summary = "List organization usage history")
    public PageResponse<UsageRecordResponse> getHistory(
            @PathVariable UUID orgId,
            @RequestParam(required = false) String metricName,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal AuthenticatedUser user) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return usageService.getUsageHistory(
                orgId,
                user.userId(),
                metricName,
                PageRequest.of(Math.max(page, 0), safeSize));
    }
}
