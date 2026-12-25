package com.fhirplatform.security;

import com.fhirplatform.common.exception.BadRequestException;
import com.fhirplatform.common.exception.ConflictException;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.common.exception.UnauthorizedException;
import com.fhirplatform.security.dto.*;
import com.fhirplatform.security.jwt.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Core authentication service: register, login, refresh tokens.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String DEFAULT_ROLE = "USER";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final LoginAttemptService loginAttemptService;

    public AuthService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider jwtTokenProvider,
                       LoginAttemptService loginAttemptService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.loginAttemptService = loginAttemptService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new ConflictException("Email already registered");
        }

        Role defaultRole = roleRepository.findByName(DEFAULT_ROLE)
                .orElseThrow(() -> new IllegalStateException("Default role '" + DEFAULT_ROLE + "' not found in database"));

        User user = new User(
                request.email(),
                passwordEncoder.encode(request.password()),
                request.firstName(),
                request.lastName()
        );
        user.addRole(defaultRole);
        user.setLastLoginAt(Instant.now());
        user = userRepository.save(user);

        log.info("New user registered: {}", user.getEmail());
        return buildAuthResponse(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        // Check lockout before querying the DB for password
        if (loginAttemptService.isLocked(request.email())) {
            throw new UnauthorizedException("Account is temporarily locked due to too many failed login attempts");
        }

        User user = userRepository.findByEmailWithRolesAndPermissions(request.email())
                .orElseThrow(() -> {
                    loginAttemptService.loginFailed(request.email());
                    return new UnauthorizedException("Invalid email or password");
                });

        if (!user.isEnabled()) {
            throw new UnauthorizedException("Account is disabled");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginAttemptService.loginFailed(request.email());
            throw new UnauthorizedException("Invalid email or password");
        }

        // Successful login — reset attempts
        loginAttemptService.loginSucceeded(request.email());
        user.setLastLoginAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);

        log.info("User logged in: {}", user.getEmail());
        return buildAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshRequest request) {
        if (request.refreshToken() == null || request.refreshToken().isBlank()) {
            throw new BadRequestException("Refresh token is required");
        }

        Claims claims = jwtTokenProvider.validateToken(request.refreshToken())
                .orElseThrow(() -> new UnauthorizedException("Invalid or expired refresh token"));

        String type = jwtTokenProvider.getTokenType(claims);
        if (!"refresh".equals(type)) {
            throw new UnauthorizedException("Invalid token type — expected refresh token");
        }

        String email = claims.getSubject();
        User user = userRepository.findByEmailWithRolesAndPermissions(email)
                .orElseThrow(() -> new UnauthorizedException("User not found"));

        if (!user.isEnabled()) {
            throw new UnauthorizedException("Account is disabled");
        }

        return buildAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public UserDto getCurrentUser(String email) {
        User user = userRepository.findByEmailWithRolesAndPermissions(email)
                .orElseThrow(() -> new UnauthorizedException("User not found"));
        return UserDto.fromEntity(user);
    }

    @Transactional(readOnly = true)
    public List<UserDto> listAllUsers() {
        return userRepository.findAllWithRolesOrderByEmailAsc().stream()
                .map(UserDto::fromEntity)
                .toList();
    }

    @Transactional
    public UserDto updateUserRole(UUID userId, String roleName) {
        if (roleName == null || roleName.isBlank()) {
            throw new BadRequestException("Role is required");
        }
        String normalized = roleName.trim().toUpperCase(Locale.ROOT);
        Role targetRole = roleRepository.findByName(normalized)
                .orElseThrow(() -> new BadRequestException("Invalid role: " + normalized));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        boolean targetIsAdmin = user.getRoles().stream()
                .anyMatch(r -> "ADMIN".equals(r.getName()));
        if (targetIsAdmin && !"ADMIN".equals(normalized)
                && userRepository.countEnabledByRoleName("ADMIN") <= 1) {
            throw new BadRequestException("Cannot change role of the last remaining ADMIN");
        }

        user.replaceRole(targetRole);
        user.setUpdatedAt(Instant.now());
        user = userRepository.save(user);

        log.info("Updated role for user {} to {}", user.getId(), targetRole.getName());
        return UserDto.fromEntity(user);
    }

    private AuthResponse buildAuthResponse(User user) {
        List<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toList());

        List<String> permissions = user.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .map(Permission::getName)
                .distinct()
                .collect(Collectors.toList());

        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getEmail(), user.getId(), roles, permissions);
        String refreshToken = jwtTokenProvider.generateRefreshToken(user.getEmail());

        return new AuthResponse(
                accessToken,
                refreshToken,
                jwtTokenProvider.getAccessTokenExpirationMs() / 1000,
                UserDto.fromEntity(user)
        );
    }
}
