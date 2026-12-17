package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.AddMemberRequest;
import com.acme.saas.dto.ApiDtos.CreateOrgRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ForbiddenException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.Organization;
import com.acme.saas.model.User;
import com.acme.saas.repository.OrgMembershipRepository;
import com.acme.saas.repository.OrganizationRepository;
import com.acme.saas.repository.UserRepository;
import java.time.Instant;
import java.util.List;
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
    public Organization createOrganization(UUID creatorUserId, CreateOrgRequest request) {
        if (organizationRepository.existsBySlug(request.slug().trim().toLowerCase())) {
            throw new BusinessValidationException("Organization slug already exists");
        }
        User creator = userRepository.findById(creatorUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Organization org = new Organization();
        org.setName(request.name().trim());
        org.setSlug(request.slug().trim().toLowerCase());
        org.setCreatedAt(Instant.now());
        Organization saved = organizationRepository.save(org);

        OrgMembership ownerMembership = new OrgMembership();
        ownerMembership.setOrganization(saved);
        ownerMembership.setUser(creator);
        ownerMembership.setRole(OrgRole.OWNER);
        ownerMembership.setCreatedAt(Instant.now());
        membershipRepository.save(ownerMembership);
        return saved;
    }

    @Transactional(readOnly = true)
    public Organization getOrganizationForMember(UUID orgId, UUID userId) {
        requireMember(orgId, userId);
        return organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
    }

    @Transactional
    public OrgMembership addMember(UUID orgId, UUID actorUserId, AddMemberRequest request) {
        OrgMembership actor = requireMember(orgId, actorUserId);
        if (actor.getRole() == OrgRole.MEMBER) {
            throw new ForbiddenException("Only owners or admins can add members");
        }
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        User targetUser = userRepository.findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Target user not found"));

        // Seeded RELIABILITY edge-case: missing duplicate membership check before insert
        OrgMembership membership = new OrgMembership();
        membership.setOrganization(org);
        membership.setUser(targetUser);
        membership.setRole(request.role());
        membership.setCreatedAt(Instant.now());
        return membershipRepository.save(membership);
    }

    @Transactional(readOnly = true)
    public List<OrgMembership> listMembers(UUID orgId, UUID actorUserId) {
        requireMember(orgId, actorUserId);
        return membershipRepository.findByOrganizationId(orgId);
    }

    public OrgMembership requireMember(UUID orgId, UUID userId) {
        return membershipRepository.findByOrganizationIdAndUserId(orgId, userId)
                .orElseThrow(() -> new ForbiddenException("User is not a member of organization " + orgId));
    }
}
