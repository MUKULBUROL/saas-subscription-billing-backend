package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.PaymentRecord;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.BillingService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final BillingService billingService;

    public InvoiceController(BillingService billingService) {
        this.billingService = billingService;
    }

    @PostMapping("/renew/{subscriptionId}")
    public Invoice issueRenewalInvoice(
            @PathVariable UUID subscriptionId,
            @RequestParam(defaultValue = "false") boolean applyPromo,
            @RequestParam(defaultValue = "true") boolean autoCharge,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.processMonthlyRenewalAndInvoice(
                subscriptionId, user.userId(), applyPromo, autoCharge);
    }

    @PostMapping("/{invoiceId}/pay")
    public PaymentRecord payInvoice(
            @PathVariable UUID invoiceId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody PayInvoiceRequest request) {
        return billingService.recordPayment(invoiceId, user.userId(), request);
    }

    @GetMapping("/org/{orgId}")
    public List<Invoice> listOrgInvoices(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return billingService.listInvoicesForOrg(orgId, user.userId());
    }
}
