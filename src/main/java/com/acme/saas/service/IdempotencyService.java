package com.acme.saas.service;

import com.acme.saas.exception.ConflictException;
import com.acme.saas.model.IdempotencyRecord;
import com.acme.saas.repository.IdempotencyRecordRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository idempotencyRecordRepository;

    public IdempotencyService(IdempotencyRecordRepository idempotencyRecordRepository) {
        this.idempotencyRecordRepository = idempotencyRecordRepository;
    }

    @Transactional(readOnly = true)
    public Optional<IdempotencyRecord> findExisting(String scope, String idempotencyKey, String canonicalPayload) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        Optional<IdempotencyRecord> existing = idempotencyRecordRepository
                .findByScopeAndIdempotencyKey(scope, idempotencyKey.trim());
        if (existing.isPresent()) {
            String requestHash = hashPayload(canonicalPayload);
            if (!existing.get().getRequestHash().equals(requestHash)) {
                throw new ConflictException(
                        "Idempotency-Key was already used with a different request payload");
            }
        }
        return existing;
    }

    @Transactional
    public void saveRecord(
            String scope,
            String idempotencyKey,
            String canonicalPayload,
            UUID resourceId,
            int responseStatus,
            String responseBody) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }
        Instant now = Instant.now();
        IdempotencyRecord record = new IdempotencyRecord();
        record.setScope(scope);
        record.setIdempotencyKey(idempotencyKey.trim());
        record.setRequestHash(hashPayload(canonicalPayload));
        record.setResourceId(resourceId);
        record.setResponseStatus(responseStatus);
        record.setResponseBody(responseBody);
        record.setCreatedAt(now);
        record.setExpiresAt(now.plus(24, ChronoUnit.HOURS));
        idempotencyRecordRepository.save(record);
    }

    public String hashPayload(String canonicalPayload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((canonicalPayload == null ? "" : canonicalPayload)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}

