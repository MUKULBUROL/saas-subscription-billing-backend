package com.acme.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.TokenService;
import com.acme.saas.service.BillingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class FailureAndConcurrencyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private BillingService billingService;

    @Autowired
    private PaymentRecordRepository paymentRecordRepository;

    @Test
    void idempotencyReplayAndConflict_historicalInvoiceImmutability_andUsageLimits() throws Exception {
        String suffix = TestSupport.uid();
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "fail-admin-" + suffix + "@acme.io");
        String ownerToken = TestSupport.registerAndGetToken(
                mockMvc, objectMapper, "fail-owner-" + suffix + "@acme.io", "Fail Owner");

        String planCode = "imm-plan-" + suffix;
        TestSupport.createPlan(mockMvc, adminToken, planCode, "Immutable Plan", 10000, 100000, 0, 10, 500);
        UUID orgId = TestSupport.createOrg(mockMvc, objectMapper, ownerToken, "Fail Org", "fail-org-" + suffix);

        // 1. Idempotent subscription creation
        String subPayload = "{\"organizationId\":\"" + orgId + "\",\"planCode\":\"" + planCode
                + "\",\"billingCycle\":\"MONTHLY\",\"seats\":5,\"paymentMethodId\":\"pm_ok\"}";
        String sub1 = mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .header("Idempotency-Key", "idem-sub-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String subId = objectMapper.readTree(sub1).get("id").asText();

        // Exact replay returns same subscription ID
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .header("Idempotency-Key", "idem-sub-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(subId));

        // Same Idempotency-Key with different payload returns 409 CONFLICT
        String diffSubPayload = "{\"organizationId\":\"" + orgId + "\",\"planCode\":\"" + planCode
                + "\",\"billingCycle\":\"ANNUAL\",\"seats\":5,\"paymentMethodId\":\"pm_ok\"}";
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .header("Idempotency-Key", "idem-sub-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(diffSubPayload))
                .andExpect(status().isConflict());

        // 2. Issue invoice, then update plan price -> historical invoice remains 10800!
        String invResp = mockMvc.perform(post("/api/v1/invoices/renew/" + subId + "?autoCharge=false")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountCents").value(10800))
                .andReturn().getResponse().getContentAsString();
        String invoiceId = objectMapper.readTree(invResp).get("id").asText();

        mockMvc.perform(put("/api/v1/plans/" + planCode)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Updated Plan\",\"monthlyPriceCents\":25000,\"annualPriceCents\":250000,"
                                + "\"currency\":\"USD\",\"trialDays\":0,\"includedSeats\":5,\"extraSeatPriceCents\":1500,"
                                + "\"maxSeats\":10,\"apiCallsLimit\":500,\"storageMbLimit\":2048}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/invoices/" + invoiceId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountCents").value(10800))
                .andExpect(jsonPath("$.lineItems[0].amountCents").value(10000));

        // 3. Usage tracking and limit enforcement
        mockMvc.perform(post("/api/v1/orgs/" + orgId + "/usage")
                        .header("Authorization", "Bearer " + ownerToken)
                        .header("Idempotency-Key", "usage-1-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"metricName\":\"api_calls\",\"quantity\":400}"))
                .andExpect(status().isCreated());

        // Replay with same Idempotency-Key does not double-count
        mockMvc.perform(post("/api/v1/orgs/" + orgId + "/usage")
                        .header("Authorization", "Bearer " + ownerToken)
                        .header("Idempotency-Key", "usage-1-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"metricName\":\"api_calls\",\"quantity\":400}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/orgs/" + orgId + "/usage/summary")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.apiCallsUsed").value(400));

        // Exceeding 500 limit is rejected
        mockMvc.perform(post("/api/v1/orgs/" + orgId + "/usage")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"metricName\":\"api_calls\",\"quantity\":150}"))
                .andExpect(status().isBadRequest());

        // 4. Malformed payload returns clean 400
        mockMvc.perform(post("/api/v1/orgs/" + orgId + "/usage")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
    }

    @Test
    void concurrentInvoicePayment_allowsOnlyOneSucceededPayment() throws Exception {
        String suffix = TestSupport.uid();
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "conc-admin-" + suffix + "@acme.io");
        String ownerEmail = "conc-owner-" + suffix + "@acme.io";
        String ownerToken = TestSupport.registerAndGetToken(mockMvc, objectMapper, ownerEmail, "Conc Owner");
        UUID ownerId = userRepository.findByEmailIgnoreCase(ownerEmail).orElseThrow().getId();

        TestSupport.createPlan(mockMvc, adminToken, "conc-plan-" + suffix, "Conc Plan", 5000, 50000, 0, 10, 1000);
        UUID orgId = TestSupport.createOrg(mockMvc, objectMapper, ownerToken, "Conc Org", "conc-org-" + suffix);

        String subResp = mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organizationId\":\"" + orgId + "\",\"planCode\":\"conc-plan-" + suffix
                                + "\",\"billingCycle\":\"MONTHLY\",\"seats\":5,\"paymentMethodId\":\"pm_ok\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String subId = objectMapper.readTree(subResp).get("id").asText();

        String invResp = mockMvc.perform(post("/api/v1/invoices/renew/" + subId + "?autoCharge=false")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        UUID invoiceId = UUID.fromString(objectMapper.readTree(invResp).get("id").asText());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    billingService.payInvoice(
                            invoiceId, ownerId, new PayInvoiceRequest("pm_ok", null), "conc-" + suffix + "-" + idx);
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            });
        }
        List<Future<Boolean>> results = pool.invokeAll(tasks);
        pool.shutdown();

        int successes = 0;
        for (Future<Boolean> f : results) {
            if (f.get()) {
                successes++;
            }
        }
        assertEquals(1, successes);
        long succeededRecords = paymentRecordRepository.findByInvoiceIdOrderByCreatedAtDesc(invoiceId).stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCEEDED)
                .count();
        assertEquals(1, succeededRecords);
    }
}

