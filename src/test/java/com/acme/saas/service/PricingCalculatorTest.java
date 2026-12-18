package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.service.PricingCalculator.PricingBreakdown;
import org.junit.jupiter.api.Test;

class PricingCalculatorTest {

    private final PricingCalculator calculator = new PricingCalculator();

    @Test
    void calculateCharge_monthlyBaseWithinIncludedSeats() {
        SubscriptionPlan plan = buildPlan(10000, 100000, 5, 1500, 20);
        PricingBreakdown breakdown = calculator.calculateCharge(plan, BillingCycle.MONTHLY, 5, false, 800);

        assertEquals(10000, breakdown.baseAmountCents());
        assertEquals(0, breakdown.extraSeatsCount());
        assertEquals(0, breakdown.discountCents());
        assertEquals(10000, breakdown.netSubtotalCents());
        assertEquals(800, breakdown.taxCents());
        assertEquals(10800, breakdown.totalCents());
    }

    @Test
    void calculateCharge_extraSeatsAnnualAndPromoDiscountsWithBigDecimalRounding() {
        SubscriptionPlan plan = buildPlan(10000, 100000, 5, 1500, 20);
        // 8 seats => 3 extra seats * 1500 = 4500 => gross = 104500
        // 15% annual discount = 15675 => after annual = 88825
        // 10% promo discount = 8882.5 -> HALF_UP = 8883 => net = 79942
        // 8% tax = 6395.36 -> HALF_UP = 6395 => total = 86337
        PricingBreakdown breakdown = calculator.calculateCharge(plan, BillingCycle.ANNUAL, 8, true, 800);

        assertEquals(104500, breakdown.grossSubtotalCents());
        assertEquals(24558, breakdown.discountCents());
        assertEquals(79942, breakdown.netSubtotalCents());
        assertEquals(6395, breakdown.taxCents());
        assertEquals(86337, breakdown.totalCents());
    }

    @Test
    void calculateProratedDifference_computesExactNonZeroSubMonthAmount() {
        int prorated = calculator.calculateProratedDifference(5400, 27000, 15, 30);
        assertEquals(10800, prorated);
        assertTrue(prorated > 0);
        assertEquals(0, calculator.calculateProratedDifference(27000, 5400, 15, 30));
        assertEquals(0, calculator.calculateProratedDifference(5400, 27000, 0, 30));
    }

    @Test
    void calculateCharge_rejectsInvalidSeatsOrTaxBps() {
        SubscriptionPlan plan = buildPlan(10000, 100000, 5, 1500, 20);
        assertThrows(BusinessValidationException.class,
                () -> calculator.calculateCharge(plan, BillingCycle.MONTHLY, 0, false, 800));
        assertThrows(BusinessValidationException.class,
                () -> calculator.calculateCharge(plan, BillingCycle.MONTHLY, 5, false, -1));
        assertThrows(BusinessValidationException.class,
                () -> calculator.calculateProratedDifference(1000, 2000, -1, 30));
    }

    private SubscriptionPlan buildPlan(int monthly, int annual, int included, int extraSeatPrice, int maxSeats) {
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode("test");
        plan.setName("Test");
        plan.setMonthlyPriceCents(monthly);
        plan.setAnnualPriceCents(annual);
        plan.setIncludedSeats(included);
        plan.setExtraSeatPriceCents(extraSeatPrice);
        plan.setMaxSeats(maxSeats);
        return plan;
    }
}

