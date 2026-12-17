package com.acme.saas.subscription.repository;

import com.acme.saas.subscription.model.Subscription;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    List<Subscription> findByCustomerId(UUID customerId);
}
