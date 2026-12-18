package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.CreatePlanRequest;
import com.acme.saas.dto.ApiDtos.PlanResponse;
import com.acme.saas.dto.ApiDtos.PlanStatusUpdateRequest;
import com.acme.saas.dto.ApiDtos.UpdatePlanRequest;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.service.PlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/plans")
@Tag(name = "Plans", description = "Subscription plan catalog and admin management")
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    @GetMapping
    @Operation(summary = "List subscription plans with optional filtering and pagination")
    public PageResponse<PlanResponse> listPlans(
            @RequestParam(required = false, defaultValue = "true") Boolean active,
            @RequestParam(required = false) String currency,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return planService.listPlans(
                active,
                currency,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by("monthlyPriceCents").ascending()));
    }

    @GetMapping("/{code}")
    @Operation(summary = "Get plan details by code")
    public PlanResponse getPlan(@PathVariable String code) {
        return planService.getPlanByCode(code);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new subscription plan (ADMIN only)")
    public PlanResponse createPlan(@Valid @RequestBody CreatePlanRequest request) {
        return planService.createPlan(request);
    }

    @PutMapping("/{code}")
    @Operation(summary = "Update an existing subscription plan (ADMIN only)")
    public PlanResponse updatePlan(
            @PathVariable String code,
            @Valid @RequestBody UpdatePlanRequest request) {
        return planService.updatePlan(code, request);
    }

    @PatchMapping("/{code}/status")
    @Operation(summary = "Activate or deactivate a subscription plan (ADMIN only)")
    public PlanResponse updatePlanStatus(
            @PathVariable String code,
            @Valid @RequestBody PlanStatusUpdateRequest request) {
        return planService.setPlanActiveStatus(code, request.active());
    }
}
