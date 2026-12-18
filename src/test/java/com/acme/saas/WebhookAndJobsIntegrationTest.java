package com.acme.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.acme.saas.dto.ApiDtos.JobRunSummaryResponse;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.model.WebhookStatus;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.SubscriptionRepository;
import com.acme.saas.repository.UserRepository;
import com.acme.saas.repository.WebhookEventRepository;
import com.acme.saas.security.TokenService;
import com.acme.saas.service.BillingJobService;
import com.acme.saas.service.WebhookService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class WebhookAndJobsIntegrationTest {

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
    private WebhookService webhookService;

    @Autowired
    private BillingJobService billingJobService;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Test
    void webhookSignatureDeduplicationAndRetryDeadLetterLifecycle() throws Exception {
        String suffix = TestSupport.uid();
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "wh-admin-" + suffix + "@acme.io");
        String ownerToken = TestSupport.registerAndGetToken(
                mockMvc, objectMapper, "wh-owner-" + suffix + "@acme.io", "WH Owner");

        TestSupport.createPlan(mockMvc, adminToken, "wh-plan-" + suffix, "WH Plan", 9900, 99000, 0, 20, 10000);
        UUID orgId = TestSupport.createOrg(mockMvc, objectMapper, ownerToken, "WH Org", "wh-org-" + suffix);

        String subResp = mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organizationId\":\"" + orgId + "\",\"planCode\":\"wh-plan-" + suffix
                                + "\",\"billingCycle\":\"MONTHLY\",\"seats\":5,\"paymentMethodId\":\"pm_pending_ach\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String subId = objectMapper.readTree(subResp).get("id").asText();

        // Issue invoice with autoCharge=true -> PENDING payment, OPEN invoice
        String invResp = mockMvc.perform(post("/api/v1/invoices/renew/" + subId + "?autoCharge=true")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString();
        String invoiceId = objectMapper.readTree(invResp).get("id").asText();

        String webhookBody = "{\"eventId\":\"evt-ok-" + suffix + "\",\"eventType\":\"payment.succeeded\","
                + "\"invoiceId\":\"" + invoiceId + "\",\"providerRef\":\"mock_wh_ref_" + suffix + "\"}";

        // 1. Invalid signature rejected
        mockMvc.perform(post("/api/v1/webhooks/mock")
                        .header("X-Webhook-Signature", "sha256=deadbeef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isUnauthorized());

        // 2. Valid signature settles invoice and payment
        String sig = webhookService.computeSignature(webhookBody);
        mockMvc.perform(post("/api/v1/webhooks/mock")
                        .header("X-Webhook-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.attempts").value(1));

        mockMvc.perform(get("/api/v1/invoices/" + invoiceId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // 3. Duplicate webhook delivery is deduplicated without incrementing attempts
        mockMvc.perform(post("/api/v1/webhooks/mock")
                        .header("X-Webhook-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.attempts").value(1));

        // 4. Failed webhook moves to FAILED_RETRYABLE and after max attempts to DEAD_LETTER
        String badEventBody = "{\"eventId\":\"evt-fail-" + suffix + "\",\"eventType\":\"payment.succeeded\","
                + "\"invoiceId\":\"00000000-0000-0000-0000-000000000099\"}";
        String badSig = webhookService.computeSignature(badEventBody);
        String failedResp = mockMvc.perform(post("/api/v1/webhooks/mock")
                        .header("X-Webhook-Signature", badSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badEventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED_RETRYABLE"))
                .andExpect(jsonPath("$.attempts").value(1))
                .andReturn().getResponse().getContentAsString();
        UUID eventId = UUID.fromString(objectMapper.readTree(failedResp).get("id").asText());

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/v1/webhooks/events/" + eventId + "/retry")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());
        }
        assertEquals(WebhookStatus.DEAD_LETTER, webhookEventRepository.findById(eventId).orElseThrow().getStatus());
    }

    @Test
    void backgroundJobs_convertTrialsAndRenewIdempotentlyWithoutDuplicateInvoices() throws Exception {
        String suffix = TestSupport.uid();
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "job-admin-" + suffix + "@acme.io");
        String ownerToken = TestSupport.registerAndGetToken(
                mockMvc, objectMapper, "job-owner-" + suffix + "@acme.io", "Job Owner");

        TestSupport.createPlan(mockMvc, adminToken, "trial-plan-" + suffix, "Trial Plan", 7900, 79000, 14, 15, 10000);
        UUID orgId = TestSupport.createOrg(mockMvc, objectMapper, ownerToken, "Job Org", "job-org-" + suffix);

        String subResp = mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organizationId\":\"" + orgId + "\",\"planCode\":\"trial-plan-" + suffix
                                + "\",\"billingCycle\":\"MONTHLY\",\"seats\":5,\"paymentMethodId\":\"pm_card_ok\",\"startTrial\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andReturn().getResponse().getContentAsString();
        UUID subId = UUID.fromString(objectMapper.readTree(subResp).get("id").asText());

        // Fast-forward trial end into the past
        Subscription sub = subscriptionRepository.findById(subId).orElseThrow();
        Instant expiredTime = Instant.now().minus(1, ChronoUnit.HOURS);
        sub.setTrialEndsAt(expiredTime);
        sub.setCurrentPeriodEnd(expiredTime);
        subscriptionRepository.save(sub);

        int beforeInvoices = invoiceRepository.findByOrganizationIdOrderByIssuedAtDesc(orgId).size();

        // First run converts trial and issues 1 invoice
        JobRunSummaryResponse run1 = billingJobService.runAllBillingJobs(Instant.now());
        assertEquals(1, run1.trialsConverted());
        int afterRun1 = invoiceRepository.findByOrganizationIdOrderByIssuedAtDesc(orgId).size();
        assertEquals(beforeInvoices + 1, afterRun1);
        assertEquals(SubscriptionStatus.ACTIVE, subscriptionRepository.findById(subId).orElseThrow().getStatus());

        // Second immediate run creates 0 duplicate invoices
        billingJobService.runAllBillingJobs(Instant.now());
        int afterRun2 = invoiceRepository.findByOrganizationIdOrderByIssuedAtDesc(orgId).size();
        assertEquals(afterRun1, afterRun2);
    }
}

