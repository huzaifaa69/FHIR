package com.fhirplatform.security.jwt;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Generates and validates JWT access / refresh tokens.
 * Signing key comes from application configuration (never hard-coded).
 */
@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);

    private final SecretKey signingKey;
    private final long accessTokenExpirationMs;
    private final long refreshTokenExpirationMs;

    public JwtTokenProvider(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.access-expiration-ms:900000}") long accessTokenExpirationMs,
            @Value("${app.jwt.refresh-expiration-ms:86400000}") long refreshTokenExpirationMs) {

        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("JWT secret must be configured and non-blank");
        }
        // Ensure key is at least 32 characters and 256 bits for HS256
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.trim().length() < 32 || keyBytes.length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 characters (256 bits)");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.accessTokenExpirationMs = accessTokenExpirationMs;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
    }

    /**
     * Generate an access token for the given user.
     */
    public String generateAccessToken(String email, UUID userId, Collection<String> roles, Collection<String> permissions) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("uid", userId.toString())
                .claim("roles", roles)
                .claim("permissions", permissions)
                .claim("type", "access")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessTokenExpirationMs)))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Generate a refresh token (carries only subject + type, no claims).
     */
    public String generateRefreshToken(String email) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("type", "refresh")
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(refreshTokenExpirationMs)))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Parse and validate a token. Returns claims if valid, empty otherwise.
     */
    public Optional<Claims> validateToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return Optional.of(claims);
        } catch (ExpiredJwtException ex) {
            log.debug("JWT expired: {}", ex.getMessage());
        } catch (JwtException ex) {
            log.warn("Invalid JWT: {}", ex.getMessage());
        }
        return Optional.empty();
    }

    /**
     * Extract the email (subject) from a validated token.
     */
    public String getEmailFromToken(String token) {
        return validateToken(token)
                .map(Claims::getSubject)
                .orElseThrow(() -> new JwtException("Invalid token"));
    }

    @SuppressWarnings("unchecked")
    public List<String> getRolesFromToken(Claims claims) {
        Object roles = claims.get("roles");
        if (roles instanceof List<?>) {
            return (List<String>) roles;
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    public List<String> getPermissionsFromToken(Claims claims) {
        Object perms = claims.get("permissions");
        if (perms instanceof List<?>) {
            return (List<String>) perms;
        }
        return List.of();
    }

    public String getTokenType(Claims claims) {
        return claims.get("type", String.class);
    }

    public long getAccessTokenExpirationMs() { return accessTokenExpirationMs; }
    public long getRefreshTokenExpirationMs() { return refreshTokenExpirationMs; }
}
