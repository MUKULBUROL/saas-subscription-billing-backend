package com.acme.saas.provider;

public interface PaymentProvider {
    String providerName();

    PaymentChargeResult charge(PaymentChargeRequest request);
}

