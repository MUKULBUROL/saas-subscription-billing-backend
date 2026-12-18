package com.acme.saas.security;

import com.acme.saas.model.PlatformRole;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TokenService {

    private final byte[] secretBytes;
    private final long ttlSeconds;

    public TokenService(
            @Value("${app.auth.hmac-secret}") String secret,
            @Value("${app.auth.token-ttl-seconds:3600}") long ttlSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("AUTH_HMAC_SECRET must be at least 32 bytes");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = ttlSeconds;
    }

    public String issueToken(UUID userId, String email) {
        return issueToken(userId, email, PlatformRole.USER, 0L);
    }

    public String issueToken(UUID userId, String email, PlatformRole role, long tokenVersion) {
        long expiresAt = Instant.now().getEpochSecond() + ttlSeconds;
        String jti = UUID.randomUUID().toString();
        String payload = userId + "|" + email + "|" + role.name() + "|" + jti + "|" + tokenVersion + "|" + expiresAt;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String sig = sign(encodedPayload);
        return encodedPayload + "." + sig;
    }

    public Optional<AuthenticatedUser> verifyToken(String token) {
        if (token == null || !token.contains(".")) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", 2);
        String expectedSig = sign(parts[0]);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            String[] fields = decoded.split("\\|", 6);
            if (fields.length != 6) {
                return Optional.empty();
            }
            long expiresAt = Long.parseLong(fields[5]);
            if (Instant.now().getEpochSecond() > expiresAt) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(
                    UUID.fromString(fields[0]),
                    fields[1],
                    PlatformRole.valueOf(fields[2]),
                    fields[3],
                    Long.parseLong(fields[4]),
                    expiresAt));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public String signPayload(String data) {
        return sign(data);
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign auth token", ex);
        }
    }
}
