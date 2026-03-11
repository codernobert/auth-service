package com.nova.auth.controller;

import com.nova.auth.dto.*;
import com.nova.auth.service.AuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import jakarta.validation.Valid;

/**
 * Public REST API for the auth microservice.
 *
 * Endpoints consumed by:
 *  - End-users / API clients  → /login, /register
 *  - Other microservices      → /validate, /me
 */
@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    // ------------------------------------------------------------------ //
    //  POST /api/auth/register                                             //
    // ------------------------------------------------------------------ //

    @PostMapping("/register")
    public Mono<ResponseEntity<RegisterResponse>> register(
            @Valid @RequestBody RegisterRequest request) {

        return authService.register(request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response))
                .onErrorResume(error -> {
                    log.error("Registration error: {}", error.getMessage());
                    return Mono.just(ResponseEntity.badRequest()
                            .body(RegisterResponse.builder()
                                    .message(error.getMessage())
                                    .status("FAILED")
                                    .build()));
                });
    }

    // ------------------------------------------------------------------ //
    //  POST /api/auth/generate-token                                              //
    // ------------------------------------------------------------------ //

    @PostMapping("/generate-token")
    public Mono<ResponseEntity<LoginResponse>> generate_token(
            @Valid @RequestBody LoginRequest request) {

        return authService.generateToken(request)
                .map(ResponseEntity::ok)
                .onErrorResume(error -> {
                    log.error("Token Generation error: {}", error.getMessage());
                    return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
                });
    }

    // ------------------------------------------------------------------ //
    //  POST /api/auth/validate                                             //
    //  Called by other microservices to verify an inbound JWT.            //
    //  Body: { "token": "<raw JWT>" }                                     //
    // ------------------------------------------------------------------ //

    @PostMapping("/validate")
    public Mono<ResponseEntity<TokenValidationResponse>> validate(
            @RequestBody TokenValidationRequest request) {

        return authService.validateToken(request.getToken())
                .map(result -> {
                    HttpStatus status = result.isValid() ? HttpStatus.OK : HttpStatus.UNAUTHORIZED;
                    return ResponseEntity.status(status).body(result);
                });
    }

    // ------------------------------------------------------------------ //
    //  GET /api/auth/me?token=<JWT>                                        //
    //  Returns the full user profile for the supplied token.              //
    //  Other services can use this to enrich audit/context data.          //
    // ------------------------------------------------------------------ //

    @GetMapping("/me")
    public Mono<ResponseEntity<UserProfileResponse>> me(
            @RequestParam String token) {

        return authService.getUserFromToken(token)
                .map(user -> ResponseEntity.ok(UserProfileResponse.builder()
                        .userId(user.getId())
                        .username(user.getUsername())
                        .email(user.getEmail())
                        .firstName(user.getFirstName())
                        .lastName(user.getLastName())
                        .status(user.getStatus())
                        .build()))
                .onErrorResume(error ->
                        Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()));
    }
}

