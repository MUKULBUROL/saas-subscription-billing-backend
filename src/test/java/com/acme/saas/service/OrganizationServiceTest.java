package com.acme.saas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.saas.dto.ApiDtos.AddMemberRequest;
import com.acme.saas.dto.ApiDtos.OrgMemberResponse;
import com.acme.saas.dto.ApiDtos.UpdateMemberRoleRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ForbiddenException;
import com.acme.saas.model.OrgMembership;
import com.acme.saas.model.OrgRole;
import com.acme.saas.model.Organization;
import com.acme.saas.model.User;
import com.acme.saas.repository.OrgMembershipRepository;
import com.acme.saas.repository.OrganizationRepository;
import com.acme.saas.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrganizationServiceTest {

    private OrganizationRepository orgRepo;
    private OrgMembershipRepository membershipRepo;
    private UserRepository userRepo;
    private OrganizationService service;

    @BeforeEach
    void setUp() {
        orgRepo = mock(OrganizationRepository.class);
        membershipRepo = mock(OrgMembershipRepository.class);
        userRepo = mock(UserRepository.class);
        service = new OrganizationService(orgRepo, membershipRepo, userRepo);
    }

    @Test
    void addMember_preventsDuplicatesAndEnforcesRoleHierarchy() {
        UUID orgId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        Organization org = new Organization();
        org.setId(orgId);
        User targetUser = new User();
        targetUser.setId(targetId);
        targetUser.setEmail("new@acme.io");
        targetUser.setDisplayName("New User");

        OrgMembership ownerM = new OrgMembership();
        ownerM.setRole(OrgRole.OWNER);
        OrgMembership memberM = new OrgMembership();
        memberM.setRole(OrgRole.MEMBER);

        when(membershipRepo.findByOrganizationIdAndUserId(orgId, memberId)).thenReturn(Optional.of(memberM));
        assertThrows(ForbiddenException.class,
                () -> service.addMember(orgId, memberId, new AddMemberRequest(targetId, OrgRole.MEMBER)));

        when(membershipRepo.findByOrganizationIdAndUserId(orgId, ownerId)).thenReturn(Optional.of(ownerM));
        when(orgRepo.findById(orgId)).thenReturn(Optional.of(org));
        when(userRepo.findById(targetId)).thenReturn(Optional.of(targetUser));
        when(membershipRepo.existsByOrganizationIdAndUserId(orgId, targetId)).thenReturn(true);

        assertThrows(ConflictException.class,
                () -> service.addMember(orgId, ownerId, new AddMemberRequest(targetId, OrgRole.ADMIN)));

        when(membershipRepo.existsByOrganizationIdAndUserId(orgId, targetId)).thenReturn(false);
        when(membershipRepo.save(any(OrgMembership.class))).thenAnswer(inv -> {
            OrgMembership m = inv.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        OrgMemberResponse added = service.addMember(orgId, ownerId, new AddMemberRequest(targetId, OrgRole.ADMIN));
        assertEquals(OrgRole.ADMIN, added.role());
        assertEquals("new@acme.io", added.email());
    }

    @Test
    void updateMemberRole_cannotDemoteLastOwner() {
        UUID orgId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        OrgMembership ownerM = new OrgMembership();
        ownerM.setRole(OrgRole.OWNER);

        when(membershipRepo.findByOrganizationIdAndUserId(orgId, ownerId)).thenReturn(Optional.of(ownerM));
        when(membershipRepo.findByOrganizationId(orgId)).thenReturn(List.of(ownerM));

        assertThrows(BusinessValidationException.class,
                () -> service.updateMemberRole(orgId, ownerId, ownerId, new UpdateMemberRoleRequest(OrgRole.ADMIN)));
    }
}

