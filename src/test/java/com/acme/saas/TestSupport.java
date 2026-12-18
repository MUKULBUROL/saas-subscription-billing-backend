package com.acme.saas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.acme.saas.model.PlatformRole;
import com.acme.saas.model.User;
import com.acme.saas.model.UserStatus;
import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.TokenService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

final class TestSupport {

    private TestSupport() {}

    static String uid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    static String registerAndGetToken(MockMvc mockMvc, ObjectMapper mapper, String email, String displayName)
            throws Exception {
        String resp = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Pass1234!\",\"displayName\":\""
                                + displayName + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = mapper.readTree(resp);
        return node.get("token").asText();
    }

    static String createAdminAndGetToken(
            UserRepository userRepo,
            PasswordEncoder encoder,
            TokenService tokenService,
            String email) {
        Instant now = Instant.now();
        User admin = new User();
        admin.setEmail(email);
        admin.setPasswordHash(encoder.encode("AdminPass123!"));
        admin.setDisplayName("Platform Admin");
        admin.setPlatformRole(PlatformRole.ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        admin.setTokenVersion(0L);
        admin.setCreatedAt(now);
        admin.setUpdatedAt(now);
        User saved = userRepo.save(admin);
        return tokenService.issueToken(
                saved.getId(), saved.getEmail(), saved.getPlatformRole(), saved.getTokenVersion());
    }

    static void createPlan(
            MockMvc mockMvc,
            String adminToken,
            String code,
            String name,
            int monthlyCents,
            int annualCents,
            int trialDays,
            int maxSeats,
            long apiCallsLimit) throws Exception {
        String body = String.format(
                "{\"code\":\"%s\",\"name\":\"%s\",\"monthlyPriceCents\":%d,\"annualPriceCents\":%d,"
                        + "\"currency\":\"USD\",\"trialDays\":%d,\"includedSeats\":5,"
                        + "\"extraSeatPriceCents\":1500,\"maxSeats\":%d,\"apiCallsLimit\":%d,"
                        + "\"storageMbLimit\":2048}",
                code, name, monthlyCents, annualCents, trialDays, maxSeats, apiCallsLimit);
        mockMvc.perform(post("/api/v1/plans")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    static UUID createOrg(MockMvc mockMvc, ObjectMapper mapper, String token, String name, String slug)
            throws Exception {
        String orgJson = mockMvc.perform(post("/api/v1/orgs")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"slug\":\"" + slug + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(orgJson).get("id").asText());
    }
}

