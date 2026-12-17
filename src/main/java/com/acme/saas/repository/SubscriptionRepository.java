package com.acme.saas.repository;

import com.acme.saas.model.Subscription;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    List<Subscription> findByOrganizationId(UUID organizationId);
}
