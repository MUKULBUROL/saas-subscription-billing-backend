package com.acme.saas.repository;

import com.acme.saas.model.UsageRecord;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsageRecordRepository extends JpaRepository<UsageRecord, UUID> {
    Optional<UsageRecord> findByIdempotencyKey(String idempotencyKey);

    Page<UsageRecord> findByOrganizationIdOrderByRecordedAtDesc(UUID organizationId, Pageable pageable);

    Page<UsageRecord> findByOrganizationIdAndMetricNameOrderByRecordedAtDesc(
            UUID organizationId, String metricName, Pageable pageable);

    @Query("SELECT COALESCE(SUM(u.quantity), 0) FROM UsageRecord u "
            + "WHERE u.subscription.id = :subscriptionId "
            + "AND u.metricName = :metricName "
            + "AND u.billingPeriodStart = :periodStart "
            + "AND u.billingPeriodEnd = :periodEnd")
    long sumUsageForPeriod(
            @Param("subscriptionId") UUID subscriptionId,
            @Param("metricName") String metricName,
            @Param("periodStart") Instant periodStart,
            @Param("periodEnd") Instant periodEnd);
}

