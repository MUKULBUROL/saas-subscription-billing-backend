package com.acme.saas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "subscription_plans")
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private int monthlyPriceCents;

    @Column(nullable = false)
    private int annualPriceCents;

    @Column(nullable = false, length = 3)
    private String currency = "USD";

    @Column(nullable = false)
    private int trialDays = 0;

    @Column(nullable = false)
    private int includedSeats = 5;

    @Column(nullable = false)
    private int extraSeatPriceCents = 1500;

    @Column(nullable = false)
    private int maxSeats;

    @Column(nullable = false)
    private long apiCallsLimit = 10000L;

    @Column(nullable = false)
    private long storageMbLimit = 1024L;

    @Column(length = 500)
    private String featuresDescription;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getMonthlyPriceCents() { return monthlyPriceCents; }
    public void setMonthlyPriceCents(int monthlyPriceCents) { this.monthlyPriceCents = monthlyPriceCents; }
    public int getAnnualPriceCents() { return annualPriceCents; }
    public void setAnnualPriceCents(int annualPriceCents) { this.annualPriceCents = annualPriceCents; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public int getTrialDays() { return trialDays; }
    public void setTrialDays(int trialDays) { this.trialDays = trialDays; }
    public int getIncludedSeats() { return includedSeats; }
    public void setIncludedSeats(int includedSeats) { this.includedSeats = includedSeats; }
    public int getExtraSeatPriceCents() { return extraSeatPriceCents; }
    public void setExtraSeatPriceCents(int extraSeatPriceCents) { this.extraSeatPriceCents = extraSeatPriceCents; }
    public int getMaxSeats() { return maxSeats; }
    public void setMaxSeats(int maxSeats) { this.maxSeats = maxSeats; }
    public long getApiCallsLimit() { return apiCallsLimit; }
    public void setApiCallsLimit(long apiCallsLimit) { this.apiCallsLimit = apiCallsLimit; }
    public long getStorageMbLimit() { return storageMbLimit; }
    public void setStorageMbLimit(long storageMbLimit) { this.storageMbLimit = storageMbLimit; }
    public String getFeaturesDescription() { return featuresDescription; }
    public void setFeaturesDescription(String featuresDescription) { this.featuresDescription = featuresDescription; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
