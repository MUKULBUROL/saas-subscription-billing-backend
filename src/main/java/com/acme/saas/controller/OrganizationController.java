package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.AddMemberRequest;
import com.acme.saas.dto.ApiDtos.CreateOrgRequest;
import com.acme.saas.dto.ApiDtos.OrgMemberResponse;
import com.acme.saas.dto.ApiDtos.OrganizationResponse;
import com.acme.saas.dto.ApiDtos.UpdateMemberRoleRequest;
import com.acme.saas.dto.ApiDtos.UpdateOrgSettingsRequest;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.OrganizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orgs")
@Tag(name = "Organizations", description = "Organization management, billing settings, and memberships")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an organization (caller becomes OWNER)")
    public OrganizationResponse create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateOrgRequest request) {
        return organizationService.createOrganization(user.userId(), request);
    }

    @GetMapping("/{orgId}")
    @Operation(summary = "Get organization details for a member")
    public OrganizationResponse get(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return organizationService.getOrganizationForMember(orgId, user.userId());
    }

    @PatchMapping("/{orgId}")
    @Operation(summary = "Update organization profile and billing settings")
    public OrganizationResponse updateSettings(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateOrgSettingsRequest request) {
        return organizationService.updateOrganizationSettings(orgId, user.userId(), request);
    }

    @PostMapping("/{orgId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a user to an organization")
    public OrgMemberResponse addMember(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody AddMemberRequest request) {
        return organizationService.addMember(orgId, user.userId(), request);
    }

    @PatchMapping("/{orgId}/members/{userId}")
    @Operation(summary = "Update an organization member's role")
    public OrgMemberResponse updateMemberRole(
            @PathVariable UUID orgId,
            @PathVariable UUID userId,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateMemberRoleRequest request) {
        return organizationService.updateMemberRole(orgId, userId, user.userId(), request);
    }

    @DeleteMapping("/{orgId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a member from an organization")
    public void removeMember(
            @PathVariable UUID orgId,
            @PathVariable UUID userId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        organizationService.removeMember(orgId, userId, user.userId());
    }

    @GetMapping("/{orgId}/members")
    @Operation(summary = "List organization members")
    public List<OrgMemberResponse> listMembers(
            @PathVariable UUID orgId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return organizationService.listMembers(orgId, user.userId());
    }
}
