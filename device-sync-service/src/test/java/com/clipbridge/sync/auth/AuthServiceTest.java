package com.clipbridge.sync.auth;

import com.clipbridge.sync.auth.dto.AuthResponse;
import com.clipbridge.sync.auth.dto.LoginRequest;
import com.clipbridge.sync.auth.dto.RegisterRequest;
import com.clipbridge.sync.common.ConflictException;
import com.clipbridge.sync.common.UnauthorizedException;
import com.clipbridge.sync.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    @Test
    void registerNormalizesEmailHashesPasswordAndReturnsJwt() {
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Secret123!")).thenReturn("hashed-pw");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(1L);
            u.setCreatedAt(Instant.now());
            return u;
        });
        when(jwtService.generateUserToken(1L, "alice@example.com")).thenReturn("jwt-token");

        AuthResponse response = authService.register(new RegisterRequest("  Alice@Example.COM ", "Secret123!", " Alice "));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals("alice@example.com", captor.getValue().getEmail());
        assertEquals("hashed-pw", captor.getValue().getPasswordHash());
        assertEquals("Alice", captor.getValue().getFullName());
        assertEquals("jwt-token", response.accessToken());
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThrows(ConflictException.class,
                () -> authService.register(new RegisterRequest("ALICE@example.com", "Secret123!", "Alice")));
    }

    @Test
    void loginRejectsBadPassword() {
        User existing = User.builder()
                .id(1L)
                .email("alice@example.com")
                .passwordHash("hashed")
                .fullName("Alice")
                .build();
        when(userRepository.findByEmailIgnoreCase("alice@example.com")).thenReturn(Optional.of(existing));
        when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

        assertThrows(UnauthorizedException.class,
                () -> authService.login(new LoginRequest("alice@example.com", "wrong")));
    }
}
