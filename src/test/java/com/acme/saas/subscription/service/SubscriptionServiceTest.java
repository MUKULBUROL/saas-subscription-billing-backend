package com.acme.saas.subscription.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.saas.subscription.model.PlanTier;
import com.acme.saas.subscription.model.Subscription;
import com.acme.saas.subscription.model.SubscriptionStatus;
import com.acme.saas.subscription.repository.SubscriptionRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SubscriptionServiceTest {

    @Test
    void createSubscription_setsActiveStatus() {
        SubscriptionRepository repo = mock(SubscriptionRepository.class);
        when(repo.save(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));

        SubscriptionService service = new SubscriptionService(repo);
        Subscription created = service.createSubscription(UUID.randomUUID(), PlanTier.GROWTH, "pm_123");

        assertEquals(SubscriptionStatus.ACTIVE, created.getStatus());
        assertNotNull(created.getCreatedAt());
    }
}
