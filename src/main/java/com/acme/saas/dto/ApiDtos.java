package com.acme.saas.dto;

import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.OrgRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public final class ApiDtos {

    private ApiDtos() {}

    public record RegisterRequest(
            @Email @NotBlank String email,
            @NotBlank String password,
            @NotBlank String displayName) {}

    public record LoginRequest(
            @Email @NotBlank String email,
            @NotBlank String password) {}

    public record AuthResponse(UUID userId, String email, String token) {}

    public record CreateOrgRequest(@NotBlank String name, @NotBlank String slug) {}

    public record AddMemberRequest(@NotNull UUID userId, @NotNull OrgRole role) {}

    public record CreatePlanRequest(
            @NotBlank String code,
            @NotBlank String name,
            @Min(0) int monthlyPriceCents,
            @Min(0) int annualPriceCents,
            @Min(1) int maxSeats) {}

    public record CreateSubscriptionRequest(
            @NotNull UUID organizationId,
            @NotBlank String planCode,
            @NotNull BillingCycle billingCycle,
            @Min(1) int seats,
            String paymentMethodId) {}

    public record UpgradeSubscriptionRequest(
            @NotBlank String newPlanCode,
            int newSeats,
            int daysRemainingInCycle) {}

    public record PayInvoiceRequest(
            String paymentMethodId,
            String providerRef) {}
}
