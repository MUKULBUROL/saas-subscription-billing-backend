package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.saas.dto.ApiDtos.CreateSubscriptionRequest;
import com.acme.saas.model.BillingCycle;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.Organization;
import com.acme.saas.model.Subscription;
import com.acme.saas.model.SubscriptionPlan;
import com.acme.saas.model.SubscriptionStatus;
import com.acme.saas.repository.OrganizationRepository;
import com.acme.saas.repository.SubscriptionPlanRepository;
import com.acme.saas.repository.SubscriptionRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SubscriptionServiceTest {

    @Test
    void createSubscription_setsActiveStatus() {
        SubscriptionRepository subRepo = mock(SubscriptionRepository.class);
        SubscriptionPlanRepository planRepo = mock(SubscriptionPlanRepository.class);
        OrganizationRepository orgRepo = mock(OrganizationRepository.class);
        OrganizationService orgService = mock(OrganizationService.class);

        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Organization org = new Organization();
        org.setId(orgId);

        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode("growth");
        plan.setMaxSeats(20);
        plan.setMonthlyPriceCents(9900);
        plan.setActive(true);

        OrgMembership membership = new OrgMembership();
        membership.setRole(OrgRole.OWNER);

        when(orgService.requireMember(orgId, userId)).thenReturn(membership);
        when(orgRepo.findById(orgId)).thenReturn(Optional.of(org));
        when(planRepo.findByCode("growth")).thenReturn(Optional.of(plan));
        when(subRepo.save(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));

        SubscriptionService service = new SubscriptionService(subRepo, planRepo, orgRepo, orgService);
        Subscription created = service.createSubscription(
                userId,
                new CreateSubscriptionRequest(orgId, "growth", BillingCycle.MONTHLY, 5, "pm_123"));

        assertEquals(SubscriptionStatus.ACTIVE, created.getStatus());
        assertNotNull(created.getCurrentPeriodEnd());
    }
}
