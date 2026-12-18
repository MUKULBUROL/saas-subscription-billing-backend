package com.acme.saas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "subscription_history")
public class SubscriptionHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subscription_id", nullable = false)
    private Subscription subscription;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column
    private SubscriptionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SubscriptionStatus toStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_plan_id")
    private SubscriptionPlan fromPlan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_plan_id", nullable = false)
    private SubscriptionPlan toPlan;

    @Column
    private Integer fromSeats;

    @Column(nullable = false)
    private int toSeats;

    @Column(nullable = false, length = 64)
    private String eventType;

    @Column(length = 255)
    private String reason;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public Subscription getSubscription() { return subscription; }
    public void setSubscription(Subscription subscription) { this.subscription = subscription; }
    public Organization getOrganization() { return organization; }
    public void setOrganization(Organization organization) { this.organization = organization; }
    public SubscriptionStatus getFromStatus() { return fromStatus; }
    public void setFromStatus(SubscriptionStatus fromStatus) { this.fromStatus = fromStatus; }
    public SubscriptionStatus getToStatus() { return toStatus; }
    public void setToStatus(SubscriptionStatus toStatus) { this.toStatus = toStatus; }
    public SubscriptionPlan getFromPlan() { return fromPlan; }
    public void setFromPlan(SubscriptionPlan fromPlan) { this.fromPlan = fromPlan; }
    public SubscriptionPlan getToPlan() { return toPlan; }
    public void setToPlan(SubscriptionPlan toPlan) { this.toPlan = toPlan; }
    public Integer getFromSeats() { return fromSeats; }
    public void setFromSeats(Integer fromSeats) { this.fromSeats = fromSeats; }
    public int getToSeats() { return toSeats; }
    public void setToSeats(int toSeats) { this.toSeats = toSeats; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public UUID getActorUserId() { return actorUserId; }
    public void setActorUserId(UUID actorUserId) { this.actorUserId = actorUserId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

