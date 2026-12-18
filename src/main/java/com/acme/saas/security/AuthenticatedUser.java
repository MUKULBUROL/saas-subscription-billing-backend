package com.acme.saas.security;

import com.acme.saas.model.PlatformRole;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        PlatformRole platformRole,
        String jti,
        long tokenVersion,
        long expiresAtEpochSeconds) {

    public AuthenticatedUser(UUID userId, String email) {
        this(userId, email, PlatformRole.USER, "", 0L, 0L);
    }
}
