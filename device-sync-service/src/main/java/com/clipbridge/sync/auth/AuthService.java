package com.clipbridge.sync.auth;

import com.clipbridge.sync.auth.dto.AuthResponse;
import com.clipbridge.sync.auth.dto.LoginRequest;
import com.clipbridge.sync.auth.dto.RegisterRequest;
import com.clipbridge.sync.auth.dto.UserSummary;
import com.clipbridge.sync.common.ConflictException;
import com.clipbridge.sync.common.UnauthorizedException;
import com.clipbridge.sync.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Handles user account registration, credential verification, and profile lookups.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Email is already registered");
        }

        User user = User.builder()
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .build();

        User saved = userRepository.save(user);
        String token = jwtService.generateUserToken(saved.getId(), saved.getEmail());
        return new AuthResponse(token, UserSummary.from(saved));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        String token = jwtService.generateUserToken(user.getId(), user.getEmail());
        return new AuthResponse(token, UserSummary.from(user));
    }

    @Transactional(readOnly = true)
    public UserSummary getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User account no longer exists"));
        return UserSummary.from(user);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
