package com.acme.saas.dto;

import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.InvoiceItemType;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.OrgStatus;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.PlatformRole;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.model.UserStatus;
import com.acme.saas.model.WebhookStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ApiDtos {

    private ApiDtos() {}

    // ---- Auth & Users ----

    public record RegisterRequest(
            @Email @NotBlank String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotBlank @Size(max = 120) String displayName) {}

    public record LoginRequest(
            @Email @NotBlank String email,
            @NotBlank String password) {}

    public record UpdateProfileRequest(
            @NotBlank @Size(max = 120) String displayName) {}

    public record AuthResponse(
            UUID userId,
            String email,
            String displayName,
            PlatformRole platformRole,
            String token) {}

    public record UserProfileResponse(
            UUID userId,
            String email,
            String displayName,
            PlatformRole platformRole,
            UserStatus status,
            Instant createdAt) {}

    // ---- Organizations & Memberships ----

    public record CreateOrgRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 120) @Pattern(regexp = "^[a-zA-Z0-9-]+$") String slug,
            @Email String billingEmail,
            @Size(min = 3, max = 3) String defaultCurrency) {}

    public record UpdateOrgSettingsRequest(
            @Size(max = 120) String name,
            @Email String billingEmail,
            @Size(min = 3, max = 3) String defaultCurrency,
            @Min(0) @Max(5000) Integer taxRateBps,
            Boolean autoChargeEnabled,
            @Size(min = 2, max = 16) @Pattern(regexp = "^[A-Z0-9-]+$") String invoicePrefix,
            OrgStatus status) {}

    public record OrganizationResponse(
            UUID id,
            String name,
            String slug,
            String billingEmail,
            OrgStatus status,
            String defaultCurrency,
            int taxRateBps,
            boolean autoChargeEnabled,
            String invoicePrefix,
            Instant createdAt,
            Instant updatedAt) {}

    public record AddMemberRequest(
            @NotNull UUID userId,
            @NotNull OrgRole role) {}

    public record UpdateMemberRoleRequest(
            @NotNull OrgRole role) {}

    public record OrgMemberResponse(
            UUID membershipId,
            UUID organizationId,
            UUID userId,
            String email,
            String displayName,
            OrgRole role,
            Instant createdAt) {}

    // ---- Plans ----

    public record CreatePlanRequest(
            @NotBlank @Size(max = 64) @Pattern(regexp = "^[a-zA-Z0-9_-]+$") String code,
            @NotBlank @Size(max = 120) String name,
            @Min(0) int monthlyPriceCents,
            @Min(0) int annualPriceCents,
            @Size(min = 3, max = 3) String currency,
            @Min(0) @Max(365) Integer trialDays,
            @Min(1) Integer includedSeats,
            @Min(0) Integer extraSeatPriceCents,
            @Min(1) int maxSeats,
            @Min(1) Long apiCallsLimit,
            @Min(1) Long storageMbLimit,
            @Size(max = 500) String featuresDescription) {}

    public record UpdatePlanRequest(
            @NotBlank @Size(max = 120) String name,
            @Min(0) int monthlyPriceCents,
            @Min(0) int annualPriceCents,
            @Size(min = 3, max = 3) String currency,
            @Min(0) @Max(365) Integer trialDays,
            @Min(1) Integer includedSeats,
            @Min(0) Integer extraSeatPriceCents,
            @Min(1) int maxSeats,
            @Min(1) Long apiCallsLimit,
            @Min(1) Long storageMbLimit,
            @Size(max = 500) String featuresDescription) {}

    public record PlanStatusUpdateRequest(boolean active) {}

    public record PlanResponse(
            UUID id,
            String code,
            String name,
            int monthlyPriceCents,
            int annualPriceCents,
            String currency,
            int trialDays,
            int includedSeats,
            int extraSeatPriceCents,
            int maxSeats,
            long apiCallsLimit,
            long storageMbLimit,
            String featuresDescription,
            boolean active,
            Instant createdAt,
            Instant updatedAt) {}

    // ---- Subscriptions ----

    public record CreateSubscriptionRequest(
            @NotNull UUID organizationId,
            @NotBlank String planCode,
            @NotNull BillingCycle billingCycle,
            @Min(1) int seats,
            String paymentMethodId,
            Boolean startTrial) {}

    public record ChangePlanRequest(
            @NotBlank String newPlanCode,
            @Min(1) int newSeats,
            BillingCycle newBillingCycle,
            Integer daysRemainingInCycle) {}

    public record CancelSubscriptionRequest(
            Boolean cancelAtPeriodEnd,
            @Size(max = 255) String reason) {}

    public record ReactivateSubscriptionRequest(
            String paymentMethodId) {}

    public record SubscriptionResponse(
            UUID id,
            UUID organizationId,
            UUID planId,
            String planCode,
            String planName,
            BillingCycle billingCycle,
            SubscriptionStatus status,
            int seats,
            String paymentMethodId,
            String currency,
            Instant trialEndsAt,
            Instant currentPeriodStart,
            Instant currentPeriodEnd,
            boolean cancelAtPeriodEnd,
            Instant cancelledAt,
            Instant createdAt,
            Instant updatedAt) {}

    public record SubscriptionChangeResponse(
            SubscriptionResponse subscription,
            int proratedChargeCents,
            String currency,
            UUID invoiceId) {}

    public record SubscriptionHistoryResponse(
            UUID id,
            UUID subscriptionId,
            SubscriptionStatus fromStatus,
            SubscriptionStatus toStatus,
            String fromPlanCode,
            String toPlanCode,
            Integer fromSeats,
            int toSeats,
            String eventType,
            String reason,
            UUID actorUserId,
            Instant createdAt) {}

    // ---- Invoices & Payments ----

    public record InvoiceLineItemResponse(
            UUID id,
            String description,
            InvoiceItemType itemType,
            int quantity,
            int unitPriceCents,
            int amountCents,
            String planCodeSnapshot,
            String currency) {}

    public record InvoiceResponse(
            UUID id,
            String invoiceNumber,
            UUID organizationId,
            UUID subscriptionId,
            String currency,
            int subtotalCents,
            int discountCents,
            int taxCents,
            int amountCents,
            InvoiceStatus status,
            Instant issuedAt,
            Instant dueAt,
            Instant paidAt,
            Instant periodStart,
            Instant periodEnd,
            String notes,
            List<InvoiceLineItemResponse> lineItems) {}

    public record PayInvoiceRequest(
            String paymentMethodId,
            String providerRef) {}

    public record PaymentRecordResponse(
            UUID id,
            UUID invoiceId,
            UUID organizationId,
            String paymentMethodId,
            int amountCents,
            String currency,
            PaymentStatus status,
            String providerRef,
            String failureCode,
            String failureReason,
            int attemptNumber,
            Instant nextRetryAt,
            Instant createdAt,
            Instant updatedAt) {}

    // ---- Webhooks ----

    public record MockWebhookPayload(
            @NotBlank String eventId,
            @NotBlank String eventType,
            UUID invoiceId,
            UUID paymentRecordId,
            String providerRef,
            PaymentStatus status,
            String failureCode,
            String failureReason) {}

    public record WebhookEventResponse(
            UUID id,
            String provider,
            String externalEventId,
            String eventType,
            WebhookStatus status,
            int attempts,
            int maxAttempts,
            Instant nextRetryAt,
            String lastError,
            Instant receivedAt,
            Instant processedAt) {}

    // ---- Usage ----

    public record RecordUsageRequest(
            @NotBlank @Pattern(regexp = "^(api_calls|storage_mb)$") String metricName,
            @Min(1) long quantity) {}

    public record UsageRecordResponse(
            UUID id,
            UUID organizationId,
            UUID subscriptionId,
            String metricName,
            long quantity,
            Instant recordedAt,
            Instant billingPeriodStart,
            Instant billingPeriodEnd) {}

    public record UsageSummaryResponse(
            UUID organizationId,
            UUID subscriptionId,
            String planCode,
            Instant periodStart,
            Instant periodEnd,
            long apiCallsUsed,
            long apiCallsLimit,
            long storageMbUsed,
            long storageMbLimit,
            int seatsUsed,
            int maxSeats,
            boolean anyLimitExceeded) {}

    // ---- Jobs ----

    public record JobRunSummaryResponse(
            int trialsConverted,
            int trialsFailed,
            int renewalsProcessed,
            int paymentsRetried,
            int webhooksRetried) {}
}
