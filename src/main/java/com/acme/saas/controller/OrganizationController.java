package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.AddMemberRequest;
import com.acme.saas.dto.ApiDtos.CreateOrgRequest;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.Organization;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.OrganizationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orgs")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Organization create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateOrgRequest request) {
        return organizationService.createOrganization(user.userId(), request);
    }

    @GetMapping("/{orgId}")
    public Organization get(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return organizationService.getOrganizationForMember(orgId, user.userId());
    }

    @PostMapping("/{orgId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public OrgMembership addMember(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody AddMemberRequest request) {
        return organizationService.addMember(orgId, user.userId(), request);
    }

    @GetMapping("/{orgId}/members")
    public List<OrgMembership> listMembers(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return organizationService.listMembers(orgId, user.userId());
    }
}
