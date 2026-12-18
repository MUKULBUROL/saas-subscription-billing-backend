package com.acme.saas.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.acme.saas.model.PlatformRole;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TokenServiceTest {

    private final TokenService tokenService =
            new TokenService("unit-test-hmac-secret-32-bytes-minimum!", 3600);

    @Test
    void issueAndVerify_roundTripsUserClaims() {
        UUID userId = UUID.randomUUID();
        String token = tokenService.issueToken(userId, "cto@acme.io", PlatformRole.ADMIN, 2L);

        Optional<AuthenticatedUser> verified = tokenService.verifyToken(token);
        assertTrue(verified.isPresent());
        assertEquals(userId, verified.get().userId());
        assertEquals("cto@acme.io", verified.get().email());
        assertEquals(PlatformRole.ADMIN, verified.get().platformRole());
        assertEquals(2L, verified.get().tokenVersion());
        assertFalse(verified.get().jti().isBlank());
    }

    @Test
    void verifyToken_rejectsTamperedMalformedOrExpiredTokens() {
        String token = tokenService.issueToken(UUID.randomUUID(), "cto@acme.io");
        assertTrue(tokenService.verifyToken(token + "tamper").isEmpty());
        assertTrue(tokenService.verifyToken("not-a-token").isEmpty());
        assertTrue(tokenService.verifyToken(null).isEmpty());

        TokenService expiredService = new TokenService("unit-test-hmac-secret-32-bytes-minimum!", -10);
        String expired = expiredService.issueToken(UUID.randomUUID(), "cto@acme.io");
        assertTrue(expiredService.verifyToken(expired).isEmpty());
    }

    @Test
    void constructor_rejectsWeakSecret() {
        assertThrows(IllegalArgumentException.class, () -> new TokenService("short-secret", 3600));
    }
}

