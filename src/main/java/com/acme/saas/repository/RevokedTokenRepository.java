package com.acme.saas.repository;

import com.acme.saas.model.RevokedToken;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RevokedTokenRepository extends JpaRepository<RevokedToken, String> {
    boolean existsByJti(String jti);

    long deleteByExpiresAtBefore(Instant cutoff);
}

