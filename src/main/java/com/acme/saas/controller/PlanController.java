package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.CreatePlanRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.repository.SubscriptionPlanRepository;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/plans")
public class PlanController {

    private final SubscriptionPlanRepository planRepository;

    public PlanController(SubscriptionPlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @GetMapping
    public List<SubscriptionPlan> listActivePlans() {
        return planRepository.findByActiveTrue();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SubscriptionPlan createPlan(@Valid @RequestBody CreatePlanRequest request) {
        if (planRepository.findByCode(request.code()).isPresent()) {
            throw new BusinessValidationException("Plan code already exists: " + request.code());
        }
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode(request.code().trim().toLowerCase());
        plan.setName(request.name().trim());
        plan.setMonthlyPriceCents(request.monthlyPriceCents());
        plan.setAnnualPriceCents(request.annualPriceCents());
        plan.setMaxSeats(request.maxSeats());
        plan.setActive(true);
        return planRepository.save(plan);
    }
}
