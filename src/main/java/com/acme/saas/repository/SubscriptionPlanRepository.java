package com.acme.saas.repository;

import com.acme.saas.model.SubscriptionPlan;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, UUID> {
    Optional<SubscriptionPlan> findByCode(String code);

    List<SubscriptionPlan> findByActiveTrue();

    Page<SubscriptionPlan> findByActive(boolean active, Pageable pageable);

    Page<SubscriptionPlan> findByActiveAndCurrencyIgnoreCase(boolean active, String currency, Pageable pageable);

    Page<SubscriptionPlan> findByCurrencyIgnoreCase(String currency, Pageable pageable);
}
