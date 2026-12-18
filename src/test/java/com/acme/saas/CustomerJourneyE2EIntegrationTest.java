package com.acme.saas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.TokenService;
import com.acme.saas.service.WebhookService;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class CustomerJourneyE2EIntegrationTest {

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

    @Test
    void completeSimulatedCustomerJourney_fromRegistrationToCancellation() throws Exception {
        String suffix = TestSupport.uid();
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "e2e-admin-" + suffix + "@acme.io");

        // 1 & 2. Register and authenticate customer
        String customerEmail = "ceo-" + suffix + "@startup.io";
        TestSupport.registerAndGetToken(mockMvc, objectMapper, customerEmail, "Startup CEO");
        String loginBody = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + customerEmail + "\",\"password\":\"Pass1234!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String customerToken = objectMapper.readTree(loginBody).get("token").asText();

        // 3. Create & list plans
        String growthCode = "e2e-growth-" + suffix;
        String scaleCode = "e2e-scale-" + suffix;
        TestSupport.createPlan(mockMvc, adminToken, growthCode, "Growth", 9900, 99000, 0, 20, 10000);
        TestSupport.createPlan(mockMvc, adminToken, scaleCode, "Scale", 24900, 249000, 0, 50, 50000);
        mockMvc.perform(get("/api/v1/plans?active=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        // 4. Create organization & subscribe
        UUID orgId = TestSupport.createOrg(
                mockMvc, objectMapper, customerToken, "Startup Inc", "startup-" + suffix);
        String subJson = mockMvc.perform(post("/api/v1/subscriptions")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "e2e-sub-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organizationId\":\"" + orgId + "\",\"planCode\":\"" + growthCode
                                + "\",\"billingCycle\":\"MONTHLY\",\"seats\":5,\"paymentMethodId\":\"pm_decline_card\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String subId = objectMapper.readTree(subJson).get("id").asText();

        // 5. Generate an invoice (open)
        String invJson = mockMvc.perform(post("/api/v1/invoices/renew/" + subId + "?autoCharge=false")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "e2e-inv-" + suffix))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.lineItems.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        String invoiceId = objectMapper.readTree(invJson).get("id").asText();

        // 6a. Process declined mock payment -> invoice FAILED, subscription PAST_DUE
        mockMvc.perform(post("/api/v1/invoices/" + invoiceId + "/pay")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "e2e-pay-1-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethodId\":\"pm_decline_card\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"));

        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAST_DUE"));

        // 6b. Retry with pending payment method -> PENDING
        String pendingPayJson = mockMvc.perform(post("/api/v1/invoices/" + invoiceId + "/retry")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "e2e-pay-2-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethodId\":\"pm_pending_ach\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String paymentId = objectMapper.readTree(pendingPayJson).get("id").asText();

        // 7 & 8. Receive simulated payment webhook -> invoice PAID, subscription ACTIVE
        String webhookPayload = "{\"eventId\":\"e2e-evt-" + suffix + "\",\"eventType\":\"payment.succeeded\","
                + "\"invoiceId\":\"" + invoiceId + "\",\"paymentRecordId\":\"" + paymentId + "\"}";
        String sig = webhookService.computeSignature(webhookPayload);
        mockMvc.perform(post("/api/v1/webhooks/mock")
                        .header("X-Webhook-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Upgrade plan to scale
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/change-plan")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPlanCode\":\"" + scaleCode + "\",\"newSeats\":6,\"daysRemainingInCycle\":15}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscription.planCode").value(scaleCode));

        // 9. Retrieve invoice history, payment history, and subscription history
        mockMvc.perform(get("/api/v1/orgs/" + orgId + "/invoices")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/v1/invoices/" + invoiceId + "/payments")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/subscriptions/" + subId + "/history")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").isNumber());

        // 10. Cancel the subscription
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/cancel")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cancelAtPeriodEnd\":false,\"reason\":\"Completed E2E cycle\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}

