package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.JobRunSummaryResponse;
import com.acme.saas.service.BillingJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/jobs")
@Tag(name = "Admin Billing Jobs", description = "Administrative trigger for idempotent billing sweeps")
public class AdminJobController {

    private final BillingJobService billingJobService;

    public AdminJobController(BillingJobService billingJobService) {
        this.billingJobService = billingJobService;
    }

    @PostMapping("/run")
    @Operation(summary = "Trigger trial conversion, renewal, payment retry, and webhook retry jobs (ADMIN only)")
    public JobRunSummaryResponse runBillingJobs() {
        return billingJobService.runAllBillingJobs(Instant.now());
    }
}
