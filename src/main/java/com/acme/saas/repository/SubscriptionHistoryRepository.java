package com.acme.saas.repository;

import com.acme.saas.model.SubscriptionHistory;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionHistoryRepository extends JpaRepository<SubscriptionHistory, UUID> {
    Page<SubscriptionHistory> findBySubscriptionIdOrderByCreatedAtDesc(UUID subscriptionId, Pageable pageable);
}

