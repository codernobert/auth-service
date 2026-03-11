package com.nova.auth.service;

import com.nova.auth.dto.*;
import com.nova.auth.exception.InvalidCredentialsException;
import com.nova.auth.exception.UserAlreadyExistsException;
import com.nova.auth.model.User;
import com.nova.auth.repository.UserRepository;
import com.nova.auth.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

/**
 * Core authentication service.
 *
 * Responsibilities:
 *  - Register new users
 *  - Authenticate users and issue JWTs
 *  - Validate tokens on behalf of other microservices (via /api/auth/validate)
 *  - Resolve the current user from a raw token string
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Value("${jwt.expiration}")
    private Long jwtExpiration;

    // ------------------------------------------------------------------ //
    //  Registration                                                        //
    // ------------------------------------------------------------------ //

    public Mono<RegisterResponse> register(RegisterRequest request) {
        return userRepository.existsByUsername(request.getUsername())
                .flatMap(usernameExists -> {
                    if (usernameExists) {
                        return Mono.error(new UserAlreadyExistsException("Username already exists"));
                    }
                    return userRepository.existsByEmail(request.getEmail());
                })
                .flatMap(emailExists -> {
                    if (emailExists) {
                        return Mono.error(new UserAlreadyExistsException("Email already exists"));
                    }

                    User newUser = User.builder()
                            .username(request.getUsername())
                            .email(request.getEmail())
                            .password(passwordEncoder.encode(request.getPassword()))
                            .firstName(request.getFirstName())
                            .lastName(request.getLastName())
                            .status(User.Status.ACTIVE.name())
                            .createdAt(LocalDateTime.now())
                            .updatedAt(LocalDateTime.now())
                            .build();

                    return userRepository.save(newUser);
                })
                .map(savedUser -> RegisterResponse.builder()
                        .userId(savedUser.getId())
                        .username(savedUser.getUsername())
                        .email(savedUser.getEmail())
                        .firstName(savedUser.getFirstName())
                        .lastName(savedUser.getLastName())
                        .message("User registered successfully")
                        .status("SUCCESS")
                        .build())
                .doOnSuccess(r -> log.info("User registered: {}", request.getUsername()))
                .doOnError(e -> log.error("Registration failed for {}: {}", request.getUsername(), e.getMessage()));
    }

    // ------------------------------------------------------------------ //
    //  Login   // Generate Token                                                            //
    // ------------------------------------------------------------------ //

    public Mono<LoginResponse> generateToken(LoginRequest request) {
        return userRepository.findActiveUserByUsername(request.getUsername())
                .switchIfEmpty(Mono.error(new InvalidCredentialsException("Invalid username or password")))
                .flatMap(user -> {
                    if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
                        return Mono.error(new InvalidCredentialsException("Invalid username or password"));
                    }
                    String token = jwtUtil.generateToken(user.getUsername(), user.getId());
                    return Mono.just(LoginResponse.builder()
                            .token(token)
                            .username(user.getUsername())
                            .email(user.getEmail())
                            .userId(user.getId())
                            .expiresIn(jwtExpiration)
                            .build());
                })
                .doOnSuccess(r -> log.info("User logged in: {}", request.getUsername()))
                .doOnError(e -> log.error("Login failed for {}: {}", request.getUsername(), e.getMessage()));
    }

    // ------------------------------------------------------------------ //
    //  Token validation  (called by other microservices)                  //
    // ------------------------------------------------------------------ //

    /**
     * Validates a raw JWT and — if valid — returns the claims embedded in it.
     * Other microservices POST the token here instead of verifying it locally,
     * so the JWT secret never needs to leave this service.
     */
    public Mono<TokenValidationResponse> validateToken(String token) {
        if (!jwtUtil.validateToken(token)) {
            return Mono.just(TokenValidationResponse.builder()
                    .valid(false)
                    .reason("Token is invalid or expired")
                    .build());
        }

        try {
            String username = jwtUtil.getUsernameFromToken(token);
            Long userId    = jwtUtil.getUserIdFromToken(token);

            return userRepository.findActiveUserByUsername(username)
                    .map(user -> TokenValidationResponse.builder()
                            .valid(true)
                            .userId(userId)
                            .username(username)
                            .email(user.getEmail())
                            .build())
                    .switchIfEmpty(Mono.just(TokenValidationResponse.builder()
                            .valid(false)
                            .reason("User not found or inactive")
                            .build()));
        } catch (Exception e) {
            log.warn("Token validation error: {}", e.getMessage());
            return Mono.just(TokenValidationResponse.builder()
                    .valid(false)
                    .reason("Malformed token")
                    .build());
        }
    }

    // ------------------------------------------------------------------ //
    //  Current-user lookup  (called by other microservices)               //
    // ------------------------------------------------------------------ //

    /**
     * Resolves the full user profile from a raw token.
     * Useful for microservices that need user details beyond just the user ID.
     */
    public Mono<User> getUserFromToken(String token) {
        try {
            String username = jwtUtil.getUsernameFromToken(token);
            return userRepository.findActiveUserByUsername(username)
                    .switchIfEmpty(Mono.error(new InvalidCredentialsException("User not found or inactive")));
        } catch (Exception e) {
            return Mono.error(new InvalidCredentialsException("Invalid token"));
        }
    }
}

