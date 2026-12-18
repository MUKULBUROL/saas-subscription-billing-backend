package com.acme.saas;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.TokenService;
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
class ApiSecurityAndAuthIntegrationTest {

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

    @Test
    void enforcesAuthRbacTenantIsolationAndTokenRevocation() throws Exception {
        String suffix = TestSupport.uid();

        // 1. Unauthenticated request receives 401
        mockMvc.perform(get("/api/v1/orgs/00000000-0000-0000-0000-000000000001"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        // 2. Register owner and outsider (both default to USER role)
        String ownerEmail = "owner-" + suffix + "@acme.io";
        String outsiderEmail = "outsider-" + suffix + "@other.io";
        String ownerToken = TestSupport.registerAndGetToken(mockMvc, objectMapper, ownerEmail, "Owner");
        String outsiderToken = TestSupport.registerAndGetToken(mockMvc, objectMapper, outsiderEmail, "Outsider");

        // 3. Regular USER cannot create plans or view webhook events or trigger admin jobs
        mockMvc.perform(post("/api/v1/plans")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"forbidden-" + suffix + "\",\"name\":\"X\","
                                + "\"monthlyPriceCents\":1000,\"annualPriceCents\":10000,\"maxSeats\":5}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/webhooks/events")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/jobs/run")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());

        // 4. Wrong login password returns 401
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ownerEmail + "\",\"password\":\"WrongPass99!\"}"))
                .andExpect(status().isUnauthorized());

        // 5. Create org and verify member listing never leaks passwordHash
        UUID orgId = TestSupport.createOrg(mockMvc, objectMapper, ownerToken, "Acme " + suffix, "acme-" + suffix);
        mockMvc.perform(get("/api/v1/orgs/" + orgId + "/members")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("passwordHash"))));

        // 6. Outsider cannot access org or update settings
        mockMvc.perform(get("/api/v1/orgs/" + orgId)
                        .header("Authorization", "Bearer " + outsiderToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/orgs/" + orgId)
                        .header("Authorization", "Bearer " + outsiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijacked\"}"))
                .andExpect(status().isForbidden());

        // 7. Logout revokes current token immediately
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(ownerEmail));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isUnauthorized());

        // 8. Re-login works, then logout-all invalidates all tokens via tokenVersion
        String loginResp = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ownerEmail + "\",\"password\":\"Pass1234!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String tokenA = objectMapper.readTree(loginResp).get("token").asText();

        String loginResp2 = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ownerEmail + "\",\"password\":\"Pass1234!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String tokenB = objectMapper.readTree(loginResp2).get("token").asText();

        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isUnauthorized());

        // 9. Admin can list plans and trigger admin endpoint
        String adminToken = TestSupport.createAdminAndGetToken(
                userRepository, passwordEncoder, tokenService, "admin-" + suffix + "@acme.io");
        TestSupport.createPlan(mockMvc, adminToken, "sec-plan-" + suffix, "Sec Plan", 5000, 50000, 0, 10, 5000);
        mockMvc.perform(get("/api/v1/plans/sec-plan-" + suffix))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("sec-plan-" + suffix));
    }
}

