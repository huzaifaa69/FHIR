package com.fhirplatform.security;

import com.fhirplatform.security.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Authentication", description = "Cookie-based user registration, login, token rotation, CSRF, and logout")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthCookieService authCookieService;

    public AuthController(AuthService authService, AuthCookieService authCookieService) {
        this.authService = authService;
        this.authCookieService = authCookieService;
    }

    @Operation(summary = "Issue CSRF cookie for SPA clients")
    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken csrfToken) {
        if (csrfToken != null) {
            csrfToken.getToken();
        }
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    @Operation(summary = "Register a new user")
    @PostMapping("/register")
    public ResponseEntity<AuthSessionResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletResponse httpResponse) {
        AuthResponse tokens = authService.register(request);
        authCookieService.setAuthCookies(httpResponse, tokens.accessToken(), tokens.refreshToken());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AuthSessionResponse(tokens.expiresIn(), authCookieService.getIdleTimeoutMinutes(), tokens.user()));
    }

    @Operation(summary = "Login with email and password (sets HttpOnly auth cookies)")
    @PostMapping("/login")
    public ResponseEntity<AuthSessionResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletResponse httpResponse) {
        AuthResponse tokens = authService.login(request);
        authCookieService.setAuthCookies(httpResponse, tokens.accessToken(), tokens.refreshToken());
        return ResponseEntity.ok(
                new AuthSessionResponse(tokens.expiresIn(), authCookieService.getIdleTimeoutMinutes(), tokens.user()));
    }

    @Operation(summary = "Rotate access and refresh cookies using the HttpOnly refresh_token cookie")
    @PostMapping("/refresh")
    public ResponseEntity<AuthSessionResponse> refresh(
            @RequestBody(required = false) RefreshRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String cookieRefreshToken = authCookieService.extractCookie(httpRequest, AuthCookieService.REFRESH_TOKEN_COOKIE);
        String effectiveToken = (cookieRefreshToken != null && !cookieRefreshToken.isBlank())
                ? cookieRefreshToken
                : (request != null ? request.refreshToken() : null);

        AuthResponse tokens = authService.refresh(new RefreshRequest(effectiveToken));
        authCookieService.setAuthCookies(httpResponse, tokens.accessToken(), tokens.refreshToken());
        return ResponseEntity.ok(
                new AuthSessionResponse(tokens.expiresIn(), authCookieService.getIdleTimeoutMinutes(), tokens.user()));
    }

    @Operation(summary = "Log out and clear HttpOnly auth cookies")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletResponse httpResponse) {
        authCookieService.clearAuthCookies(httpResponse);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Get current authenticated user")
    @GetMapping("/me")
    public ResponseEntity<UserDto> me(Authentication authentication) {
        String email = authentication.getName();
        UserDto user = authService.getCurrentUser(email);
        return ResponseEntity.ok(user);
    }
}
