package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.AddMemberRequest;
import com.acme.saas.dto.ApiDtos.CreateOrgRequest;
import com.acme.saas.dto.ApiDtos.OrgMemberResponse;
import com.acme.saas.dto.ApiDtos.OrganizationResponse;
import com.acme.saas.dto.ApiDtos.UpdateMemberRoleRequest;
import com.acme.saas.dto.ApiDtos.UpdateOrgSettingsRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ForbiddenException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.OrgStatus;
import com.acme.saas.model.Organization;
import com.acme.saas.model.User;
import com.acme.saas.repository.OrgMembershipRepository;
import com.acme.saas.repository.OrganizationRepository;
import com.acme.saas.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final OrgMembershipRepository membershipRepository;
    private final UserRepository userRepository;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            OrgMembershipRepository membershipRepository,
            UserRepository userRepository) {
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public OrganizationResponse createOrganization(UUID creatorUserId, CreateOrgRequest request) {
        String normalizedSlug = request.slug().trim().toLowerCase(Locale.ROOT);
        if (organizationRepository.existsBySlug(normalizedSlug)) {
            throw new ConflictException("Organization slug already exists");
        }
        User creator = userRepository.findById(creatorUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Instant now = Instant.now();
        Organization org = new Organization();
        org.setName(request.name().trim());
        org.setSlug(normalizedSlug);
        org.setBillingEmail(request.billingEmail() != null && !request.billingEmail().isBlank()
                ? request.billingEmail().trim().toLowerCase(Locale.ROOT)
                : creator.getEmail());
        org.setDefaultCurrency(request.defaultCurrency() != null && !request.defaultCurrency().isBlank()
                ? request.defaultCurrency().trim().toUpperCase(Locale.ROOT)
                : "USD");
        org.setStatus(OrgStatus.ACTIVE);
        org.setTaxRateBps(800);
        org.setAutoChargeEnabled(true);
        org.setInvoicePrefix("INV");
        org.setCreatedAt(now);
        org.setUpdatedAt(now);
        Organization saved = organizationRepository.save(org);

        OrgMembership ownerMembership = new OrgMembership();
        ownerMembership.setOrganization(saved);
        ownerMembership.setUser(creator);
        ownerMembership.setRole(OrgRole.OWNER);
        ownerMembership.setCreatedAt(now);
        membershipRepository.save(ownerMembership);

        return toOrgResponse(saved);
    }

    @Transactional(readOnly = true)
    public OrganizationResponse getOrganizationForMember(UUID orgId, UUID userId) {
        requireMember(orgId, userId);
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        return toOrgResponse(org);
    }

    @Transactional
    public OrganizationResponse updateOrganizationSettings(
            UUID orgId,
            UUID actorUserId,
            UpdateOrgSettingsRequest request) {
        requireAdminOrOwner(orgId, actorUserId);
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        if (request.name() != null && !request.name().isBlank()) {
            org.setName(request.name().trim());
        }
        if (request.billingEmail() != null && !request.billingEmail().isBlank()) {
            org.setBillingEmail(request.billingEmail().trim().toLowerCase(Locale.ROOT));
        }
        if (request.defaultCurrency() != null && !request.defaultCurrency().isBlank()) {
            org.setDefaultCurrency(request.defaultCurrency().trim().toUpperCase(Locale.ROOT));
        }
        if (request.taxRateBps() != null) {
            org.setTaxRateBps(request.taxRateBps());
        }
        if (request.autoChargeEnabled() != null) {
            org.setAutoChargeEnabled(request.autoChargeEnabled());
        }
        if (request.invoicePrefix() != null && !request.invoicePrefix().isBlank()) {
            org.setInvoicePrefix(request.invoicePrefix().trim().toUpperCase(Locale.ROOT));
        }
        if (request.status() != null) {
            org.setStatus(request.status());
        }
        org.setUpdatedAt(Instant.now());
        return toOrgResponse(organizationRepository.save(org));
    }

    @Transactional
    public OrgMemberResponse addMember(UUID orgId, UUID actorUserId, AddMemberRequest request) {
        OrgMembership actor = requireAdminOrOwner(orgId, actorUserId);
        if (request.role() == OrgRole.OWNER && actor.getRole() != OrgRole.OWNER) {
            throw new ForbiddenException("Only organization owners can assign OWNER role");
        }
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        User targetUser = userRepository.findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Target user not found"));

        if (membershipRepository.existsByOrganizationIdAndUserId(orgId, request.userId())) {
            throw new ConflictException("User is already a member of this organization");
        }

        OrgMembership membership = new OrgMembership();
        membership.setOrganization(org);
        membership.setUser(targetUser);
        membership.setRole(request.role());
        membership.setCreatedAt(Instant.now());
        return toMemberResponse(membershipRepository.save(membership));
    }

    @Transactional
    public OrgMemberResponse updateMemberRole(
            UUID orgId,
            UUID targetUserId,
            UUID actorUserId,
            UpdateMemberRoleRequest request) {
        OrgMembership actor = requireAdminOrOwner(orgId, actorUserId);
        if (actor.getRole() != OrgRole.OWNER) {
            throw new ForbiddenException("Only organization owners can change member roles");
        }
        OrgMembership target = membershipRepository.findByOrganizationIdAndUserId(orgId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization membership not found"));

        if (target.getRole() == OrgRole.OWNER && request.role() != OrgRole.OWNER) {
            long ownerCount = membershipRepository.findByOrganizationId(orgId).stream()
                    .filter(m -> m.getRole() == OrgRole.OWNER)
                    .count();
            if (ownerCount <= 1) {
                throw new BusinessValidationException("Cannot demote the last organization owner");
            }
        }
        target.setRole(request.role());
        return toMemberResponse(membershipRepository.save(target));
    }

    @Transactional
    public void removeMember(UUID orgId, UUID targetUserId, UUID actorUserId) {
        OrgMembership actor = requireAdminOrOwner(orgId, actorUserId);
        OrgMembership target = membershipRepository.findByOrganizationIdAndUserId(orgId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization membership not found"));

        if (target.getRole() == OrgRole.OWNER) {
            if (actor.getRole() != OrgRole.OWNER) {
                throw new ForbiddenException("Only organization owners can remove an owner");
            }
            long ownerCount = membershipRepository.findByOrganizationId(orgId).stream()
                    .filter(m -> m.getRole() == OrgRole.OWNER)
                    .count();
            if (ownerCount <= 1) {
                throw new BusinessValidationException("Cannot remove the last organization owner");
            }
        }
        membershipRepository.delete(target);
    }

    @Transactional(readOnly = true)
    public List<OrgMemberResponse> listMembers(UUID orgId, UUID actorUserId) {
        requireMember(orgId, actorIdOrThrow(actorUserId));
        return membershipRepository.findByOrganizationId(orgId).stream()
                .map(this::toMemberResponse)
                .toList();
    }

    public OrgMembership requireMember(UUID orgId, UUID userId) {
        return membershipRepository.findByOrganizationIdAndUserId(orgId, userId)
                .orElseThrow(() -> new ForbiddenException("User is not a member of organization " + orgId));
    }

    public OrgMembership requireAdminOrOwner(UUID orgId, UUID userId) {
        OrgMembership membership = requireMember(orgId, userId);
        if (membership.getRole() == OrgRole.MEMBER) {
            throw new ForbiddenException("Owner or admin organization role is required");
        }
        return membership;
    }

    public Organization requireActiveOrganization(UUID orgId) {
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (org.getStatus() != OrgStatus.ACTIVE) {
            throw new BusinessValidationException("Organization is not active");
        }
        return org;
    }

    private UUID actorIdOrThrow(UUID userId) {
        if (userId == null) {
            throw new ForbiddenException("Actor user is required");
        }
        return userId;
    }

    private OrganizationResponse toOrgResponse(Organization org) {
        return new OrganizationResponse(
                org.getId(),
                org.getName(),
                org.getSlug(),
                org.getBillingEmail(),
                org.getStatus(),
                org.getDefaultCurrency(),
                org.getTaxRateBps(),
                org.isAutoChargeEnabled(),
                org.getInvoicePrefix(),
                org.getCreatedAt(),
                org.getUpdatedAt());
    }

    private OrgMemberResponse toMemberResponse(OrgMembership m) {
        return new OrgMemberResponse(
                m.getId(),
                m.getOrganization().getId(),
                m.getUser().getId(),
                m.getUser().getEmail(),
                m.getUser().getDisplayName(),
                m.getRole(),
                m.getCreatedAt());
    }
}
