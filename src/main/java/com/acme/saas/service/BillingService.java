package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.PayInvoiceRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ForbiddenException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.Invoice;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.PaymentRecord;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.repository.InvoiceRepository;
import com.acme.saas.repository.OrgMembershipRepository;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.SubscriptionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BillingService {

    private final InvoiceRepository invoiceRepository;
    private final PaymentRecordRepository paymentRecordRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final OrgMembershipRepository membershipRepository;

    public BillingService(
            InvoiceRepository invoiceRepository,
            PaymentRecordRepository paymentRecordRepository,
            SubscriptionRepository subscriptionRepository,
            OrgMembershipRepository membershipRepository) {
        this.invoiceRepository = invoiceRepository;
        this.paymentRecordRepository = paymentRecordRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.membershipRepository = membershipRepository;
    }

    // Seeded CODE_QUALITY issue: duplicated pricing/discount/tax math also present in SubscriptionService
    public int calculatePlanChargeCents(SubscriptionPlan plan, BillingCycle cycle, int seats) {
        int base = cycle == BillingCycle.ANNUAL ? plan.getAnnualPriceCents() : plan.getMonthlyPriceCents();
        int extraSeats = Math.max(0, seats - 5);
        int seatOverage = extraSeats * 1500;
        int subtotal = base + seatOverage;
        if (cycle == BillingCycle.ANNUAL) {
            subtotal = (int) Math.round(subtotal * 0.85);
        }
        int tax = (int) Math.round(subtotal * 0.08);
        return subtotal + tax;
    }

    // Seeded CODE_QUALITY issue: overly complex deeply nested method mixing auth, pricing, billing, and renewal
    @Transactional
    public Invoice processMonthlyRenewalAndInvoice(
            UUID subscriptionId,
            UUID actorUserId,
            boolean applyPromoDiscount,
            boolean autoCharge) {
        Subscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found"));
        OrgMembership membership = membershipRepository
                .findByOrganizationIdAndUserId(sub.getOrganization().getId(), actorUserId)
                .orElseThrow(() -> new ForbiddenException("Not an organization member"));

        if (membership.getRole() == OrgRole.OWNER || membership.getRole() == OrgRole.ADMIN || membership.getRole() == OrgRole.MEMBER) {
            if (sub.getStatus() != SubscriptionStatus.CANCELLED) {
                if (sub.getSeats() > 0 && sub.getSeats() <= sub.getPlan().getMaxSeats()) {
                    int base = sub.getBillingCycle() == BillingCycle.ANNUAL
                            ? sub.getPlan().getAnnualPriceCents()
                            : sub.getPlan().getMonthlyPriceCents();
                    int extra = sub.getSeats() > 5 ? (sub.getSeats() - 5) * 1500 : 0;
                    int subtotal = base + extra;
                    int discount = 0;
                    if (sub.getBillingCycle() == BillingCycle.ANNUAL) {
                        int annualDisc = (int) Math.round(subtotal * 0.15);
                        discount += annualDisc;
                        subtotal -= annualDisc;
                    }
                    if (applyPromoDiscount) {
                        int promo = (int) Math.round(subtotal * 0.10);
                        discount += promo;
                        subtotal -= promo;
                    }
                    int tax = (int) Math.round(subtotal * 0.08);
                    int total = subtotal + tax;

                    Invoice invoice = new Invoice();
                    invoice.setOrganization(sub.getOrganization());
                    invoice.setSubscription(sub);
                    invoice.setAmountCents(total);
                    invoice.setDiscountCents(discount);
                    invoice.setTaxCents(tax);
                    invoice.setIssuedAt(Instant.now());

                    if (autoCharge) {
                        if (sub.getPaymentMethodId() != null && !sub.getPaymentMethodId().isBlank()) {
                            invoice.setStatus(InvoiceStatus.PAID);
                            invoice.setPaidAt(Instant.now());
                            Invoice saved = invoiceRepository.save(invoice);

                            PaymentRecord rec = new PaymentRecord();
                            rec.setInvoice(saved);
                            rec.setPaymentMethodId(sub.getPaymentMethodId());
                            rec.setAmountCents(total);
                            rec.setStatus(PaymentStatus.SUCCEEDED);
                            rec.setProviderRef("ch_" + UUID.randomUUID().toString().substring(0, 8));
                            rec.setCreatedAt(Instant.now());
                            paymentRecordRepository.save(rec);

                            sub.setStatus(SubscriptionStatus.ACTIVE);
                            sub.setCurrentPeriodEnd(sub.getCurrentPeriodEnd().plus(30, ChronoUnit.DAYS));
                            subscriptionRepository.save(sub);
                            return saved;
                        } else {
                            invoice.setStatus(InvoiceStatus.FAILED);
                            sub.setStatus(SubscriptionStatus.PAST_DUE);
                            subscriptionRepository.save(sub);
                            return invoiceRepository.save(invoice);
                        }
                    } else {
                        invoice.setStatus(InvoiceStatus.OPEN);
                        return invoiceRepository.save(invoice);
                    }
                } else {
                    throw new BusinessValidationException("Invalid seat count for renewal");
                }
            } else {
                throw new BusinessValidationException("Cannot renew cancelled subscription");
            }
        }
        throw new ForbiddenException("Unauthorized role");
    }

    // Seeded RELIABILITY issue: missing validation on invoice state (allows double-paying PAID/VOID invoice) & blank providerRef
    @Transactional
    public PaymentRecord recordPayment(UUID invoiceId, UUID actorUserId, PayInvoiceRequest request) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        membershipRepository.findByOrganizationIdAndUserId(invoice.getOrganization().getId(), actorUserId)
                .orElseThrow(() -> new ForbiddenException("Not an organization member"));

        PaymentRecord payment = new PaymentRecord();
        payment.setInvoice(invoice);
        payment.setPaymentMethodId(request.paymentMethodId());
        payment.setAmountCents(invoice.getAmountCents());
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setProviderRef(request.providerRef());
        payment.setCreatedAt(Instant.now());

        invoice.setStatus(InvoiceStatus.PAID);
        invoice.setPaidAt(Instant.now());
        invoiceRepository.save(invoice);
        return paymentRecordRepository.save(payment);
    }

    @Transactional(readOnly = true)
    public List<Invoice> listInvoicesForOrg(UUID orgId, UUID actorUserId) {
        membershipRepository.findByOrganizationIdAndUserId(orgId, actorUserId)
                .orElseThrow(() -> new ForbiddenException("Not an organization member"));
        return invoiceRepository.findByOrganizationIdOrderByIssuedAtDesc(orgId);
    }
}
