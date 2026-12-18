package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.MockWebhookPayload;
import com.acme.saas.dto.ApiDtos.WebhookEventResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.exception.UnauthorizedException;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.WebhookEvent;
import com.acme.saas.model.WebhookStatus;
import com.acme.saas.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final String MOCK_PROVIDER = "mock";

    private final WebhookEventRepository webhookEventRepository;
    private final BillingService billingService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTx;
    private final byte[] webhookSecretBytes;

    public WebhookService(
            WebhookEventRepository webhookEventRepository,
            BillingService billingService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${app.webhook.mock-secret}") String webhookSecret) {
        this.webhookEventRepository = webhookEventRepository;
        this.billingService = billingService;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.webhookSecretBytes = webhookSecret.getBytes(StandardCharsets.UTF_8);
    }

    public WebhookEventResponse ingestMockWebhook(String rawBody, String signatureHeader) {
        verifySignature(rawBody, signatureHeader);
        MockWebhookPayload payload = parsePayload(rawBody);

        Optional<WebhookEvent> existingOpt = webhookEventRepository
                .findByProviderAndExternalEventId(MOCK_PROVIDER, payload.eventId().trim());
        if (existingOpt.isPresent()) {
            WebhookEvent existing = existingOpt.get();
            if (existing.getStatus() == WebhookStatus.PROCESSED) {
                log.info("Deduplicated already-processed webhook event {}", existing.getExternalEventId());
                return toResponse(existing);
            }
            return processPersistedEvent(existing.getId());
        }

        WebhookEvent event = new WebhookEvent();
        event.setProvider(MOCK_PROVIDER);
        event.setExternalEventId(payload.eventId().trim());
        event.setEventType(payload.eventType().trim());
        event.setPayloadJson(rawBody);
        event.setSignature(signatureHeader);
        event.setStatus(WebhookStatus.RECEIVED);
        event.setAttempts(0);
        event.setMaxAttempts(5);
        event.setReceivedAt(Instant.now());
        WebhookEvent saved = webhookEventRepository.save(event);

        return processPersistedEvent(saved.getId());
    }

    public WebhookEventResponse retryEvent(UUID eventId) {
        WebhookEvent event = webhookEventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook event not found"));
        if (event.getStatus() == WebhookStatus.PROCESSED) {
            return toResponse(event);
        }
        return processPersistedEvent(eventId);
    }

    public WebhookEventResponse processPersistedEvent(UUID eventId) {
        WebhookEvent event = webhookEventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook event not found"));
        if (event.getStatus() == WebhookStatus.PROCESSED) {
            return toResponse(event);
        }

        Instant now = Instant.now();
        event.setStatus(WebhookStatus.PROCESSING);
        event.setAttempts(event.getAttempts() + 1);
        webhookEventRepository.save(event);

        try {
            requiresNewTx.executeWithoutResult(status -> {
                MockWebhookPayload payload = parsePayload(event.getPayloadJson());
                dispatchEvent(payload);
            });
            event.setStatus(WebhookStatus.PROCESSED);
            event.setProcessedAt(Instant.now());
            event.setNextRetryAt(null);
            event.setLastError(null);
        } catch (Exception ex) {
            log.warn("Webhook processing failed for event {} (attempt {}): {}",
                    event.getExternalEventId(), event.getAttempts(), ex.getMessage());
            String errorMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            event.setLastError(errorMsg.length() > 480 ? errorMsg.substring(0, 480) : errorMsg);
            if (event.getAttempts() >= event.getMaxAttempts()) {
                event.setStatus(WebhookStatus.DEAD_LETTER);
                event.setNextRetryAt(null);
            } else {
                event.setStatus(WebhookStatus.FAILED_RETRYABLE);
                long delayMinutes = (long) Math.pow(2, event.getAttempts());
                event.setNextRetryAt(now.plus(delayMinutes, ChronoUnit.MINUTES));
            }
        }

        return toResponse(webhookEventRepository.save(event));
    }

    @Transactional(readOnly = true)
    public PageResponse<WebhookEventResponse> listEvents(WebhookStatus status, Pageable pageable) {
        Page<WebhookEvent> page = status != null
                ? webhookEventRepository.findByStatus(status, pageable)
                : webhookEventRepository.findAll(pageable);
        return PageResponse.from(page.map(this::toResponse));
    }

    public String computeSignature(String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecretBytes, "HmacSHA256"));
            byte[] raw = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign webhook payload", ex);
        }
    }

    private void verifySignature(String rawBody, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new UnauthorizedException("Missing webhook signature");
        }
        String expected = computeSignature(rawBody);
        String normalizedProvided = signatureHeader.startsWith("sha256=")
                ? signatureHeader.trim()
                : "sha256=" + signatureHeader.trim();
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                normalizedProvided.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Invalid webhook signature");
        }
    }

    private MockWebhookPayload parsePayload(String rawBody) {
        try {
            MockWebhookPayload payload = objectMapper.readValue(rawBody, MockWebhookPayload.class);
            if (payload.eventId() == null || payload.eventId().isBlank()
                    || payload.eventType() == null || payload.eventType().isBlank()) {
                throw new BusinessValidationException("Webhook payload requires eventId and eventType");
            }
            return payload;
        } catch (BusinessValidationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessValidationException("Malformed webhook JSON payload");
        }
    }

    private void dispatchEvent(MockWebhookPayload payload) {
        switch (payload.eventType()) {
            case "payment.succeeded" -> billingService.applyWebhookPaymentSettlement(
                    payload.invoiceId(),
                    payload.paymentRecordId(),
                    payload.providerRef(),
                    PaymentStatus.SUCCEEDED,
                    null,
                    null);
            case "payment.declined" -> billingService.applyWebhookPaymentSettlement(
                    payload.invoiceId(),
                    payload.paymentRecordId(),
                    payload.providerRef(),
                    PaymentStatus.DECLINED,
                    payload.failureCode() != null ? payload.failureCode() : "CARD_DECLINED",
                    payload.failureReason() != null ? payload.failureReason() : "Declined via webhook");
            case "payment.failed" -> billingService.applyWebhookPaymentSettlement(
                    payload.invoiceId(),
                    payload.paymentRecordId(),
                    payload.providerRef(),
                    PaymentStatus.FAILED,
                    payload.failureCode() != null ? payload.failureCode() : "PAYMENT_FAILED",
                    payload.failureReason() != null ? payload.failureReason() : "Failed via webhook");
            case "payment.pending" -> billingService.applyWebhookPaymentSettlement(
                    payload.invoiceId(),
                    payload.paymentRecordId(),
                    payload.providerRef(),
                    PaymentStatus.PENDING,
                    null,
                    null);
            default -> throw new BusinessValidationException(
                    "Unsupported webhook event type: " + payload.eventType());
        }
    }

    private WebhookEventResponse toResponse(WebhookEvent e) {
        return new WebhookEventResponse(
                e.getId(),
                e.getProvider(),
                e.getExternalEventId(),
                e.getEventType(),
                e.getStatus(),
                e.getAttempts(),
                e.getMaxAttempts(),
                e.getNextRetryAt(),
                e.getLastError(),
                e.getReceivedAt(),
                e.getProcessedAt());
    }
}

