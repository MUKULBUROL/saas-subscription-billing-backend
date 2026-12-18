package com.acme.saas.repository;

import com.acme.saas.model.WebhookEvent;
import com.acme.saas.model.WebhookStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByProviderAndExternalEventId(String provider, String externalEventId);

    List<WebhookEvent> findByStatusAndNextRetryAtBefore(WebhookStatus status, Instant cutoff);

    Page<WebhookEvent> findByStatus(WebhookStatus status, Pageable pageable);
}

