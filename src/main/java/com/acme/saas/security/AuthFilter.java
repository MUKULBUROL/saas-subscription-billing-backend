package com.acme.saas.security;

import com.acme.saas.model.User;
import com.acme.saas.model.UserStatus;
import com.acme.saas.repository.RevokedTokenRepository;
import com.acme.saas.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthFilter extends OncePerRequestFilter {

    private final TokenService tokenService;
    private final UserRepository userRepository;
    private final RevokedTokenRepository revokedTokenRepository;

    public AuthFilter(
            TokenService tokenService,
            UserRepository userRepository,
            RevokedTokenRepository revokedTokenRepository) {
        this.tokenService = tokenService;
        this.userRepository = userRepository;
        this.revokedTokenRepository = revokedTokenRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            tokenService.verifyToken(token).ifPresent(this::authenticateIfValid);
        }
        filterChain.doFilter(request, response);
    }

    private void authenticateIfValid(AuthenticatedUser candidate) {
        if (candidate.jti() != null && !candidate.jti().isBlank()
                && revokedTokenRepository.existsByJti(candidate.jti())) {
            return;
        }
        Optional<User> userOpt = userRepository.findById(candidate.userId());
        if (userOpt.isEmpty()) {
            return;
        }
        User user = userOpt.get();
        if (user.getStatus() != UserStatus.ACTIVE || user.getTokenVersion() != candidate.tokenVersion()) {
            return;
        }
        AuthenticatedUser verifiedUser = new AuthenticatedUser(
                user.getId(),
                user.getEmail(),
                user.getPlatformRole(),
                candidate.jti(),
                candidate.tokenVersion(),
                candidate.expiresAtEpochSeconds());
        var auth = new UsernamePasswordAuthenticationToken(
                verifiedUser,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getPlatformRole().name())));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
