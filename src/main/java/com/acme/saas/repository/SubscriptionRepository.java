package com.acme.saas.repository;

import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    List<Subscription> findByOrganizationId(UUID organizationId);

    Page<Subscription> findByOrganizationId(UUID organizationId, Pageable pageable);

    Page<Subscription> findByOrganizationIdAndStatus(UUID organizationId, SubscriptionStatus status, Pageable pageable);

    Optional<Subscription> findByIdempotencyKey(String idempotencyKey);

    Optional<Subscription> findFirstByOrganizationIdAndStatusInOrderByCreatedAtDesc(
            UUID organizationId, Collection<SubscriptionStatus> statuses);

    @Query("SELECT s FROM Subscription s JOIN FETCH s.organization JOIN FETCH s.plan "
            + "WHERE s.status = :status AND s.trialEndsAt < :cutoff")
    List<Subscription> findByStatusAndTrialEndsAtBefore(
            @Param("status") SubscriptionStatus status,
            @Param("cutoff") Instant cutoff);

    @Query("SELECT s FROM Subscription s JOIN FETCH s.organization JOIN FETCH s.plan "
            + "WHERE s.status IN :statuses AND s.currentPeriodEnd < :cutoff")
    List<Subscription> findByStatusInAndCurrentPeriodEndBefore(
            @Param("statuses") Collection<SubscriptionStatus> statuses,
            @Param("cutoff") Instant cutoff);
}
