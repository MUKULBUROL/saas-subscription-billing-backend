package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.WebhookEventResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.model.WebhookStatus;
import com.acme.saas.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "Webhooks", description = "Signed webhook ingestion, deduplication, and retry inspection")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/mock")
    @Operation(summary = "Ingest a signed mock payment provider webhook event")
    public WebhookEventResponse ingestMockWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Webhook-Signature", required = false) String signature) {
        return webhookService.ingestMockWebhook(rawPayload, signature);
    }

    @GetMapping("/events")
    @Operation(summary = "List persisted webhook events (ADMIN only)")
    public PageResponse<WebhookEventResponse> listEvents(
            @RequestParam(required = false) WebhookStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return webhookService.listEvents(
                status,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by("receivedAt").descending()));
    }

    @PostMapping("/events/{id}/retry")
    @Operation(summary = "Retry processing a failed webhook event (ADMIN only)")
    public WebhookEventResponse retryEvent(@PathVariable UUID id) {
        return webhookService.retryEvent(id);
    }
}

