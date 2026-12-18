package com.acme.saas.controller;

import com.acme.saas.dto.ApiDtos.AuthResponse;
import com.acme.saas.dto.ApiDtos.LoginRequest;
import com.acme.saas.dto.ApiDtos.RegisterRequest;
import com.acme.saas.dto.ApiDtos.UpdateProfileRequest;
import com.acme.saas.dto.ApiDtos.UserProfileResponse;
import com.acme.saas.security.AuthenticatedUser;
import com.acme.saas.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Customer registration, login, token revocation, and profile")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a new customer user")
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate and obtain a bearer token")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke the current bearer token")
    public void logout(@AuthenticationPrincipal AuthenticatedUser user) {
        authService.logout(user);
    }

    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Invalidate all active bearer tokens for the current user")
    public void logoutAll(@AuthenticationPrincipal AuthenticatedUser user) {
        authService.logoutAllSessions(user.userId());
    }

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user profile")
    public UserProfileResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.getProfile(user.userId());
    }

    @PatchMapping("/me")
    @Operation(summary = "Update current authenticated user profile")
    public UserProfileResponse updateMe(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateProfileRequest request) {
        return authService.updateProfile(user.userId(), request);
    }
}
