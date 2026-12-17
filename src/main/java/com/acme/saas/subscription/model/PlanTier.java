package com.acme.saas.subscription.model;

public enum PlanTier {
    STARTER(2900),
    GROWTH(9900),
    SCALE(29900);

    private final int monthlyPriceCents;

    PlanTier(int monthlyPriceCents) {
        this.monthlyPriceCents = monthlyPriceCents;
    }

    public int getMonthlyPriceCents() {
        return monthlyPriceCents;
    }
}
