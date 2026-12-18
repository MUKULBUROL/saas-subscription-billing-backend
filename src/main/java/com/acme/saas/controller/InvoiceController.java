package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.InvoiceResponse;
import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.dto.ApiDtos.PaymentRecordResponse;
import com.acme.saas.dto.PageResponse;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.BillingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Invoices & Payments", description = "Invoice issuance, line items, payments, retries, and voiding")
public class InvoiceController {

    private final BillingService billingService;

    public InvoiceController(BillingService billingService) {
        this.billingService = billingService;
    }

    @PostMapping("/invoices/renew/{subscriptionId}")
    @Operation(summary = "Issue a renewal invoice and optionally execute auto-charge")
    public InvoiceResponse issueRenewalInvoice(
            @PathVariable UUID subscriptionId,
            @RequestParam(defaultValue = "false") boolean applyPromo,
            @RequestParam(defaultValue = "true") boolean autoCharge,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.issueRenewalInvoice(
                subscriptionId, user.userId(), applyPromo, autoCharge, idempotencyKey);
    }

    @GetMapping("/invoices/{invoiceId}")
    @Operation(summary = "Get invoice details including immutable line items")
    public InvoiceResponse getInvoice(
            @PathVariable UUID invoiceId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.getInvoice(invoiceId, user.userId());
    }

    @GetMapping("/orgs/{orgId}/invoices")
    @Operation(summary = "List organization invoices with optional status filter and pagination")
    public PageResponse<InvoiceResponse> listOrgInvoices(
            @PathVariable UUID orgId,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal AuthenticatedUser user) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return billingService.listInvoicesForOrg(
                orgId,
                user.userId(),
                status,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by("issuedAt").descending()));
    }

    @PostMapping("/invoices/{invoiceId}/pay")
    @Operation(summary = "Pay an OPEN or FAILED invoice via the payment provider")
    public PaymentRecordResponse payInvoice(
            @PathVariable UUID invoiceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) PayInvoiceRequest request) {
        return billingService.payInvoice(invoiceId, user.userId(), request, idempotencyKey);
    }

    @PostMapping("/invoices/{invoiceId}/retry")
    @Operation(summary = "Retry payment on a FAILED or OPEN invoice")
    public PaymentRecordResponse retryPayment(
            @PathVariable UUID invoiceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) PayInvoiceRequest request) {
        String pm = request != null ? request.paymentMethodId() : null;
        return billingService.retryInvoicePayment(invoiceId, user.userId(), pm, idempotencyKey);
    }

    @PostMapping("/invoices/{invoiceId}/void")
    @Operation(summary = "Void an OPEN or FAILED invoice")
    public InvoiceResponse voidInvoice(
            @PathVariable UUID invoiceId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.voidInvoice(invoiceId, user.userId());
    }

    @GetMapping("/invoices/{invoiceId}/payments")
    @Operation(summary = "List payment attempts for an invoice")
    public List<PaymentRecordResponse> listInvoicePayments(
            @PathVariable UUID invoiceId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.listPaymentsForInvoice(invoiceId, user.userId());
    }

    @GetMapping("/orgs/{orgId}/payments")
    @Operation(summary = "List payment attempts for an organization")
    public PageResponse<PaymentRecordResponse> listOrgPayments(
            @PathVariable UUID orgId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal AuthenticatedUser user) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return billingService.listPaymentsForOrg(
                orgId,
                user.userId(),
                PageRequest.of(Math.max(page, 0), safeSize));
    }
}
