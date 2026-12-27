package com.fhirplatform.security.dto;

/**
 * Browser-safe authentication session response.
 * Access and refresh tokens are delivered exclusively in HttpOnly cookies, never in JSON.
 */
public record AuthSessionResponse(
        long expiresIn,
        int idleTimeoutMinutes,
        UserDto user
) {}
