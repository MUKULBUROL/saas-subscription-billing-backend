package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.CreatePlanRequest;
import com.acme.saas.dto.ApiDtos.PlanResponse;
import com.acme.saas.dto.ApiDtos.UpdatePlanRequest;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.repository.SubscriptionPlanRepository;
import java.time.Instant;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlanService {

    private final SubscriptionPlanRepository planRepository;

    public PlanService(SubscriptionPlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<PlanResponse> listPlans(Boolean active, String currency, Pageable pageable) {
        Page<SubscriptionPlan> page;
        if (active != null && currency != null && !currency.isBlank()) {
            page = planRepository.findByActiveAndCurrencyIgnoreCase(active, currency.trim(), pageable);
        } else if (active != null) {
            page = planRepository.findByActive(active, pageable);
        } else if (currency != null && !currency.isBlank()) {
            page = planRepository.findByCurrencyIgnoreCase(currency.trim(), pageable);
        } else {
            page = planRepository.findAll(pageable);
        }
        return PageResponse.from(page.map(this::toPlanResponse));
    }

    @Transactional(readOnly = true)
    public PlanResponse getPlanByCode(String code) {
        SubscriptionPlan plan = planRepository.findByCode(normalizeCode(code))
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + code));
        return toPlanResponse(plan);
    }

    @Transactional
    public PlanResponse createPlan(CreatePlanRequest request) {
        String code = normalizeCode(request.code());
        if (planRepository.findByCode(code).isPresent()) {
            throw new ConflictException("Plan code already exists: " + code);
        }
        int includedSeats = request.includedSeats() != null ? request.includedSeats() : 5;
        if (includedSeats > request.maxSeats()) {
            throw new BusinessValidationException("includedSeats cannot exceed maxSeats");
        }

        Instant now = Instant.now();
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode(code);
        plan.setName(request.name().trim());
        plan.setMonthlyPriceCents(request.monthlyPriceCents());
        plan.setAnnualPriceCents(request.annualPriceCents());
        plan.setCurrency(normalizeCurrency(request.currency()));
        plan.setTrialDays(request.trialDays() != null ? request.trialDays() : 0);
        plan.setIncludedSeats(includedSeats);
        plan.setExtraSeatPriceCents(request.extraSeatPriceCents() != null ? request.extraSeatPriceCents() : 1500);
        plan.setMaxSeats(request.maxSeats());
        plan.setApiCallsLimit(request.apiCallsLimit() != null ? request.apiCallsLimit() : 10000L);
        plan.setStorageMbLimit(request.storageMbLimit() != null ? request.storageMbLimit() : 1024L);
        plan.setFeaturesDescription(request.featuresDescription());
        plan.setActive(true);
        plan.setCreatedAt(now);
        plan.setUpdatedAt(now);

        return toPlanResponse(planRepository.save(plan));
    }

    @Transactional
    public PlanResponse updatePlan(String code, UpdatePlanRequest request) {
        SubscriptionPlan plan = planRepository.findByCode(normalizeCode(code))
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + code));

        int includedSeats = request.includedSeats() != null ? request.includedSeats() : plan.getIncludedSeats();
        if (includedSeats > request.maxSeats()) {
            throw new BusinessValidationException("includedSeats cannot exceed maxSeats");
        }

        plan.setName(request.name().trim());
        plan.setMonthlyPriceCents(request.monthlyPriceCents());
        plan.setAnnualPriceCents(request.annualPriceCents());
        if (request.currency() != null && !request.currency().isBlank()) {
            plan.setCurrency(normalizeCurrency(request.currency()));
        }
        if (request.trialDays() != null) {
            plan.setTrialDays(request.trialDays());
        }
        plan.setIncludedSeats(includedSeats);
        if (request.extraSeatPriceCents() != null) {
            plan.setExtraSeatPriceCents(request.extraSeatPriceCents());
        }
        plan.setMaxSeats(request.maxSeats());
        if (request.apiCallsLimit() != null) {
            plan.setApiCallsLimit(request.apiCallsLimit());
        }
        if (request.storageMbLimit() != null) {
            plan.setStorageMbLimit(request.storageMbLimit());
        }
        plan.setFeaturesDescription(request.featuresDescription());
        plan.setUpdatedAt(Instant.now());

        return toPlanResponse(planRepository.save(plan));
    }

    @Transactional
    public PlanResponse setPlanActiveStatus(String code, boolean active) {
        SubscriptionPlan plan = planRepository.findByCode(normalizeCode(code))
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + code));
        plan.setActive(active);
        plan.setUpdatedAt(Instant.now());
        return toPlanResponse(planRepository.save(plan));
    }

    private String normalizeCode(String code) {
        return code.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeCurrency(String currency) {
        return currency != null && !currency.isBlank()
                ? currency.trim().toUpperCase(Locale.ROOT)
                : "USD";
    }

    public PlanResponse toPlanResponse(SubscriptionPlan plan) {
        return new PlanResponse(
                plan.getId(),
                plan.getCode(),
                plan.getName(),
                plan.getMonthlyPriceCents(),
                plan.getAnnualPriceCents(),
                plan.getCurrency(),
                plan.getTrialDays(),
                plan.getIncludedSeats(),
                plan.getExtraSeatPriceCents(),
                plan.getMaxSeats(),
                plan.getApiCallsLimit(),
                plan.getStorageMbLimit(),
                plan.getFeaturesDescription(),
                plan.isActive(),
                plan.getCreatedAt(),
                plan.getUpdatedAt());
    }
}

