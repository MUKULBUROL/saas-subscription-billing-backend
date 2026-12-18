package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.AuthResponse;
import com.acme.saas.dto.ApiDtos.LoginRequest;
import com.acme.saas.dto.ApiDtos.RegisterRequest;
import com.acme.saas.dto.ApiDtos.UpdateProfileRequest;
import com.acme.saas.dto.ApiDtos.UserProfileResponse;
import com.acme.saas.exception.ConflictException;
import com.acme.saas.exception.ForbiddenException;
import com.acme.saas.exception.ResourceNotFoundException;
import com.acme.saas.exception.UnauthorizedException;
import com.acme.saas.model.PlatformRole;
import com.acme.saas.model.RevokedToken;
import com.acme.saas.model.User;
import com.acme.saas.model.UserStatus;
import com.acme.saas.repository.RevokedTokenRepository;
import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.security.TokenService;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RevokedTokenRepository revokedTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    public AuthService(
            UserRepository userRepository,
            RevokedTokenRepository revokedTokenRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService) {
        this.userRepository = userRepository;
        this.revokedTokenRepository = revokedTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Email is already registered");
        }
        Instant now = Instant.now();
        User user = new User();
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName().trim());
        user.setPlatformRole(PlatformRole.USER);
        user.setStatus(UserStatus.ACTIVE);
        user.setTokenVersion(0L);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);

        User saved = userRepository.save(user);
        String token = tokenService.issueToken(
                saved.getId(), saved.getEmail(), saved.getPlatformRole(), saved.getTokenVersion());
        return new AuthResponse(
                saved.getId(), saved.getEmail(), saved.getDisplayName(), saved.getPlatformRole(), token);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ForbiddenException("Account is suspended");
        }
        String token = tokenService.issueToken(
                user.getId(), user.getEmail(), user.getPlatformRole(), user.getTokenVersion());
        return new AuthResponse(
                user.getId(), user.getEmail(), user.getDisplayName(), user.getPlatformRole(), token);
    }

    @Transactional
    public void logout(AuthenticatedUser authenticatedUser) {
        if (authenticatedUser.jti() == null || authenticatedUser.jti().isBlank()) {
            return;
        }
        if (revokedTokenRepository.existsByJti(authenticatedUser.jti())) {
            return;
        }
        User user = userRepository.findById(authenticatedUser.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        RevokedToken revoked = new RevokedToken();
        revoked.setJti(authenticatedUser.jti());
        revoked.setUser(user);
        revoked.setExpiresAt(Instant.ofEpochSecond(authenticatedUser.expiresAtEpochSeconds()));
        revoked.setRevokedAt(Instant.now());
        revokedTokenRepository.save(revoked);
    }

    @Transactional
    public void logoutAllSessions(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setTokenVersion(user.getTokenVersion() + 1);
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return toProfileResponse(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setDisplayName(request.displayName().trim());
        user.setUpdatedAt(Instant.now());
        return toProfileResponse(userRepository.save(user));
    }

    private UserProfileResponse toProfileResponse(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getPlatformRole(),
                user.getStatus(),
                user.getCreatedAt());
    }
}
