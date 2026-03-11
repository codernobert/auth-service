package com.nova.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response returned by POST /api/auth/validate.
 * Other microservices call this endpoint to verify an inbound JWT
 * without needing to hold the JWT secret themselves.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TokenValidationResponse {

    /** Whether the token is valid and not expired. */
    private boolean valid;

    /** The user ID embedded in the token (null if invalid). */
    private Long userId;

    /** The username embedded in the token (null if invalid). */
    private String username;

    /** The email of the user (null if invalid). */
    private String email;

    /** Human-readable reason when valid=false. */
    private String reason;
}

