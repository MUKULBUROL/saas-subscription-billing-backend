package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.RecordUsageRequest;
import com.acme.saas.dto.ApiDtos.UsageRecordResponse;
import com.acme.saas.dto.ApiDtos.UsageSummaryResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.model.UsageRecord;
import com.acme.saas.repository.SubscriptionRepository;
import com.acme.saas.repository.UsageRecordRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsageService {

    private final UsageRecordRepository usageRecordRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final OrganizationService organizationService;

    public UsageService(
            UsageRecordRepository usageRecordRepository,
            SubscriptionRepository subscriptionRepository,
            OrganizationService organizationService) {
        this.usageRecordRepository = usageRecordRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.organizationService = organizationService;
    }

    @Transactional
    public UsageRecordResponse recordUsage(
            UUID orgId,
            UUID actorUserId,
            RecordUsageRequest request,
            String idempotencyKey) {
        organizationService.requireMember(orgId, actorUserId);

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<UsageRecord> existing = usageRecordRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                return toResponse(existing.get());
            }
        }

        Subscription activeSub = findUsableSubscription(orgId);
        SubscriptionPlan plan = activeSub.getPlan();
        long currentTotal = usageRecordRepository.sumUsageForPeriod(
                activeSub.getId(),
                request.metricName(),
                activeSub.getCurrentPeriodStart(),
                activeSub.getCurrentPeriodEnd());

        long limit = resolveMetricLimit(plan, request.metricName());
        if (currentTotal + request.quantity() > limit) {
            throw new BusinessValidationException(
                    "Usage limit exceeded for " + request.metricName()
                            + ": current=" + currentTotal + ", requested=" + request.quantity() + ", limit=" + limit);
        }

        UsageRecord record = new UsageRecord();
        record.setOrganization(activeSub.getOrganization());
        record.setSubscription(activeSub);
        record.setMetricName(request.metricName());
        record.setQuantity(request.quantity());
        record.setRecordedAt(Instant.now());
        record.setBillingPeriodStart(activeSub.getCurrentPeriodStart());
        record.setBillingPeriodEnd(activeSub.getCurrentPeriodEnd());
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            record.setIdempotencyKey(idempotencyKey.trim());
        }

        return toResponse(usageRecordRepository.save(record));
    }

    @Transactional(readOnly = true)
    public UsageSummaryResponse getUsageSummary(UUID orgId, UUID actorUserId) {
        organizationService.requireMember(orgId, actorUserId);
        Subscription activeSub = findUsableSubscription(orgId);
        SubscriptionPlan plan = activeSub.getPlan();

        long apiCallsUsed = usageRecordRepository.sumUsageForPeriod(
                activeSub.getId(), "api_calls", activeSub.getCurrentPeriodStart(), activeSub.getCurrentPeriodEnd());
        long storageMbUsed = usageRecordRepository.sumUsageForPeriod(
                activeSub.getId(), "storage_mb", activeSub.getCurrentPeriodStart(), activeSub.getCurrentPeriodEnd());

        boolean exceeded = apiCallsUsed > plan.getApiCallsLimit()
                || storageMbUsed > plan.getStorageMbLimit()
                || activeSub.getSeats() > plan.getMaxSeats();

        return new UsageSummaryResponse(
                orgId,
                activeSub.getId(),
                plan.getCode(),
                activeSub.getCurrentPeriodStart(),
                activeSub.getCurrentPeriodEnd(),
                apiCallsUsed,
                plan.getApiCallsLimit(),
                storageMbUsed,
                plan.getStorageMbLimit(),
                activeSub.getSeats(),
                plan.getMaxSeats(),
                exceeded);
    }

    @Transactional(readOnly = true)
    public PageResponse<UsageRecordResponse> getUsageHistory(
            UUID orgId,
            UUID actorUserId,
            String metricName,
            Pageable pageable) {
        organizationService.requireMember(orgId, actorUserId);
        Page<UsageRecord> page = metricName != null && !metricName.isBlank()
                ? usageRecordRepository.findByOrganizationIdAndMetricNameOrderByRecordedAtDesc(
                        orgId, metricName.trim(), pageable)
                : usageRecordRepository.findByOrganizationIdOrderByRecordedAtDesc(orgId, pageable);
        return PageResponse.from(page.map(this::toResponse));
    }

    private Subscription findUsableSubscription(UUID orgId) {
        return subscriptionRepository
                .findFirstByOrganizationIdAndStatusInOrderByCreatedAtDesc(
                        orgId, List.of(SubscriptionStatus.TRIALING, SubscriptionStatus.ACTIVE))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No active or trialing subscription found for organization " + orgId));
    }

    private long resolveMetricLimit(SubscriptionPlan plan, String metricName) {
        return switch (metricName) {
            case "api_calls" -> plan.getApiCallsLimit();
            case "storage_mb" -> plan.getStorageMbLimit();
            default -> throw new BusinessValidationException("Unsupported usage metric: " + metricName);
        };
    }

    private UsageRecordResponse toResponse(UsageRecord r) {
        return new UsageRecordResponse(
                r.getId(),
                r.getOrganization().getId(),
                r.getSubscription().getId(),
                r.getMetricName(),
                r.getQuantity(),
                r.getRecordedAt(),
                r.getBillingPeriodStart(),
                r.getBillingPeriodEnd());
    }
}

