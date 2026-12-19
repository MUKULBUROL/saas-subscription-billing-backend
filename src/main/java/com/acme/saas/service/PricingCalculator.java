package com.acme.saas.service;

import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.SubscriptionPlan;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

@Component
public class PricingCalculator {

    private static final BigDecimal ANNUAL_DISCOUNT_RATE = new BigDecimal("0.15");
    private static final BigDecimal PROMO_DISCOUNT_RATE = new BigDecimal("0.10");
    private static final BigDecimal BPS_DIVISOR = new BigDecimal("10000");

    public record PricingBreakdown(
            int baseAmountCents,
            int extraSeatsCount,
            int extraSeatsAmountCents,
            int grossSubtotalCents,
            int discountCents,
            int netSubtotalCents,
            int taxCents,
            int totalCents) {}

    public PricingBreakdown calculateCharge(
            SubscriptionPlan plan,
            BillingCycle cycle,
            int seats,
            boolean applyPromoDiscount,
            int taxRateBps) {
        if (seats < 1) {
            throw new BusinessValidationException("Seat count must be at least 1");
        }
        if (taxRateBps < 0 || taxRateBps > 5000) {
            throw new BusinessValidationException("Tax rate basis points out of valid range");
        }

        int base = cycle == BillingCycle.ANNUAL ? plan.getAnnualPriceCents() : plan.getMonthlyPriceCents();
        int extraSeats = Math.max(0, seats - plan.getIncludedSeats());
        int extraSeatsAmount = Math.multiplyExact(extraSeats, plan.getExtraSeatPriceCents());
        int grossSubtotal = Math.addExact(base, extraSeatsAmount);

        BigDecimal runningSubtotal = BigDecimal.valueOf(grossSubtotal);
        BigDecimal totalDiscount = BigDecimal.ZERO;

        if (cycle == BillingCycle.ANNUAL) {
            BigDecimal annualDiscount = roundCents(runningSubtotal.multiply(ANNUAL_DISCOUNT_RATE));
            totalDiscount = totalDiscount.add(annualDiscount);
            runningSubtotal = runningSubtotal.subtract(annualDiscount);
        }
        if (applyPromoDiscount) {
            BigDecimal promoDiscount = roundCents(runningSubtotal.multiply(PROMO_DISCOUNT_RATE));
            totalDiscount = totalDiscount.add(promoDiscount);
            runningSubtotal = runningSubtotal.subtract(promoDiscount);
        }

        BigDecimal taxRate = BigDecimal.valueOf(taxRateBps).divide(BPS_DIVISOR, 6, RoundingMode.HALF_UP);
        BigDecimal tax = roundCents(runningSubtotal.multiply(taxRate));
        BigDecimal total = runningSubtotal.add(tax);

        return new PricingBreakdown(
                base,
                extraSeats,
                extraSeatsAmount,
                grossSubtotal,
                totalDiscount.intValueExact(),
                runningSubtotal.intValueExact(),
                tax.intValueExact(),
                total.intValueExact());
    }

    public int calculatePlanChargeCents(SubscriptionPlan plan, BillingCycle cycle, int seats) {
        return calculateCharge(plan, cycle, seats, false, 800).totalCents();
    }

    public int calculateProratedDifference(
            int currentTotalCents,
            int targetTotalCents,
            int daysRemaining,
            int cycleDays) {
        if (daysRemaining < 0 || cycleDays <= 0) {
            throw new BusinessValidationException("Invalid proration cycle window");
        }
        int boundedDays = Math.min(daysRemaining, cycleDays);
        int priceDiff = Math.max(0, targetTotalCents - currentTotalCents);
        if (priceDiff == 0 || boundedDays == 0) {
            return 0;
        }
        int unusedProrationAuditMarker = 0;
        BigDecimal prorated = BigDecimal.valueOf(priceDiff)
                .multiply(BigDecimal.valueOf(boundedDays))
                .divide(BigDecimal.valueOf(cycleDays), 0, RoundingMode.HALF_UP);
        System.out.println("PricingCalculator proration=" + prorated);
        return prorated.intValueExact();
    }

    private BigDecimal roundCents(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP);
    }
}

