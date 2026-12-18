package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.InvoiceResponse;
import com.acme.saas.dto.ApiDtos.JobRunSummaryResponse;
import com.acme.saas.dto.ApiDtos.PaymentRecordResponse;
import com.acme.saas.model.InvoiceStatus;
import com.acme.saas.model.PaymentRecord;
import com.acme.saas.model.PaymentStatus;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.model.WebhookEvent;
import com.acme.saas.model.WebhookStatus;
import com.acme.saas.repository.PaymentRecordRepository;
import com.acme.saas.repository.SubscriptionRepository;
import com.acme.saas.repository.WebhookEventRepository;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class BillingJobService {

    private static final Logger log = LoggerFactory.getLogger(BillingJobService.class);

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRecordRepository paymentRecordRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final SubscriptionService subscriptionService;
    private final BillingService billingService;
    private final WebhookService webhookService;

    public BillingJobService(
            SubscriptionRepository subscriptionRepository,
            PaymentRecordRepository paymentRecordRepository,
            WebhookEventRepository webhookEventRepository,
            SubscriptionService subscriptionService,
            BillingService billingService,
            WebhookService webhookService) {
        this.subscriptionRepository = subscriptionRepository;
        this.paymentRecordRepository = paymentRecordRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.subscriptionService = subscriptionService;
        this.billingService = billingService;
        this.webhookService = webhookService;
    }

    @Scheduled(fixedDelayString = "${app.jobs.fixed-delay-ms:60000}")
    public void scheduledSweep() {
        runAllBillingJobs(Instant.now());
    }

    public JobRunSummaryResponse runAllBillingJobs(Instant referenceTime) {
        int trialsConverted = 0;
        int trialsFailed = 0;
        int renewalsProcessed = 0;
        int paymentsRetried = 0;
        int webhooksRetried = 0;

        // 1. Process elapsed trials
        List<Subscription> expiredTrials = subscriptionRepository
                .findByStatusAndTrialEndsAtBefore(SubscriptionStatus.TRIALING, referenceTime);
        for (Subscription sub : expiredTrials) {
            try {
                if (sub.isCancelAtPeriodEnd()) {
                    subscriptionService.validateTransition(sub.getStatus(), SubscriptionStatus.CANCELLED);
                    sub.setStatus(SubscriptionStatus.CANCELLED);
                    sub.setCancelledAt(referenceTime);
                    sub.setCancelAtPeriodEnd(false);
                    sub.setUpdatedAt(referenceTime);
                    subscriptionRepository.save(sub);
                    subscriptionService.recordHistory(
                            sub, SubscriptionStatus.TRIALING, SubscriptionStatus.CANCELLED,
                            sub.getPlan(), sub.getPlan(), sub.getSeats(), sub.getSeats(),
                            "TRIAL_CANCELLED", "Cancelled at trial end", null);
                    continue;
                }
                String idemKey = "trial-conv:" + sub.getId() + ":" + sub.getTrialEndsAt().getEpochSecond();
                InvoiceResponse inv = billingService.issueRenewalInvoiceInternal(
                        sub, false, sub.getOrganization().isAutoChargeEnabled(), idemKey, null);
                if (inv.status() == InvoiceStatus.PAID || inv.status() == InvoiceStatus.OPEN) {
                    trialsConverted++;
                } else {
                    trialsFailed++;
                }
            } catch (Exception ex) {
                log.warn("Failed processing trial expiration for subscription {}: {}", sub.getId(), ex.getMessage());
                trialsFailed++;
            }
        }

        // 2. Process due active renewals (and cancelAtPeriodEnd completions)
        List<Subscription> dueSubscriptions = subscriptionRepository
                .findByStatusInAndCurrentPeriodEndBefore(List.of(SubscriptionStatus.ACTIVE), referenceTime);
        for (Subscription sub : dueSubscriptions) {
            try {
                if (sub.isCancelAtPeriodEnd()) {
                    subscriptionService.validateTransition(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED);
                    sub.setStatus(SubscriptionStatus.CANCELLED);
                    sub.setCancelledAt(referenceTime);
                    sub.setCancelAtPeriodEnd(false);
                    sub.setUpdatedAt(referenceTime);
                    subscriptionRepository.save(sub);
                    subscriptionService.recordHistory(
                            sub, SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED,
                            sub.getPlan(), sub.getPlan(), sub.getSeats(), sub.getSeats(),
                            "PERIOD_END_CANCELLED", "Subscription cancelled at period end", null);
                    continue;
                }
                String idemKey = "renewal:" + sub.getId() + ":" + sub.getCurrentPeriodEnd().getEpochSecond();
                billingService.issueRenewalInvoiceInternal(
                        sub, false, sub.getOrganization().isAutoChargeEnabled(), idemKey, null);
                renewalsProcessed++;
            } catch (Exception ex) {
                log.warn("Failed renewal job for subscription {}: {}", sub.getId(), ex.getMessage());
            }
        }

        // 3. Retry due failed/declined payments
        List<PaymentRecord> duePayments = paymentRecordRepository.findByStatusInAndNextRetryAtBefore(
                List.of(PaymentStatus.FAILED, PaymentStatus.DECLINED), referenceTime);
        for (PaymentRecord payment : duePayments) {
            try {
                if (payment.getInvoice().getStatus() == InvoiceStatus.PAID
                        || payment.getInvoice().getStatus() == InvoiceStatus.VOID) {
                    payment.setNextRetryAt(null);
                    paymentRecordRepository.save(payment);
                    continue;
                }
                String idemKey = "retry:" + payment.getInvoice().getId()
                        + ":attempt:" + (payment.getAttemptNumber() + 1);
                PaymentRecordResponse retried = billingService.retryInvoicePayment(
                        payment.getInvoice().getId(), null, null, idemKey);
                payment.setNextRetryAt(null);
                paymentRecordRepository.save(payment);
                if (retried != null) {
                    paymentsRetried++;
                }
            } catch (Exception ex) {
                log.warn("Payment retry failed for invoice {}: {}", payment.getInvoice().getId(), ex.getMessage());
                payment.setNextRetryAt(null);
                paymentRecordRepository.save(payment);
            }
        }

        // 4. Retry retryable webhook events
        List<WebhookEvent> retryableWebhooks = webhookEventRepository
                .findByStatusAndNextRetryAtBefore(WebhookStatus.FAILED_RETRYABLE, referenceTime);
        for (WebhookEvent event : retryableWebhooks) {
            webhookService.processPersistedEvent(event.getId());
            webhooksRetried++;
        }

        return new JobRunSummaryResponse(
                trialsConverted, trialsFailed, renewalsProcessed, paymentsRetried, webhooksRetried);
    }
}

