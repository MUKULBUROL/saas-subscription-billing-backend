package com.acme.saas.service;

import com.acme.saas.dto.ApiDtos.AuthResponse;
import com.acme.saas.dto.ApiDtos.LoginRequest;
import com.acme.saas.dto.ApiDtos.RegisterRequest;
import com.acme.saas.exception.BusinessValidationException;
import com.acme.saas.model.User;
import com.acme.saas.repository.UserRepository;
import com.acme.saas.security.TokenService;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmailIgnoreCase(request.email())) {
            throw new BusinessValidationException("Email is already registered");
        }
        User user = new User();
        user.setEmail(request.email().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName().trim());
        user.setCreatedAt(Instant.now());
        User saved = userRepository.save(user);
        String token = tokenService.issueToken(saved.getId(), saved.getEmail());
        return new AuthResponse(saved.getId(), saved.getEmail(), token);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new BusinessValidationException("Invalid email or password"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessValidationException("Invalid email or password");
        }
        String token = tokenService.issueToken(user.getId(), user.getEmail());
        return new AuthResponse(user.getId(), user.getEmail(), token);
    }
}
