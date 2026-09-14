package com.fhirplatform.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks failed login attempts and locks accounts after threshold.
 * Uses in-memory tracking. In production with multiple instances,
 * this should be backed by Redis.
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final int maxAttempts;
    private final Duration lockDuration;
    private final UserRepository userRepository;

    // In-memory tracker: email → attempt count
    private final Map<String, AttemptInfo> attempts = new ConcurrentHashMap<>();

    public LoginAttemptService(
            @Value("${app.security.max-login-attempts:5}") int maxAttempts,
            @Value("${app.security.lock-duration-minutes:15}") int lockMinutes,
            UserRepository userRepository) {
        this.maxAttempts = maxAttempts;
        this.lockDuration = Duration.ofMinutes(lockMinutes);
        this.userRepository = userRepository;
    }

    /**
     * Register a failed login attempt. Locks the account if threshold exceeded.
     */
    public void loginFailed(String email) {
        AttemptInfo info = attempts.compute(email, (k, v) -> {
            if (v == null) return new AttemptInfo(1, Instant.now());
            return new AttemptInfo(v.count + 1, Instant.now());
        });

        if (info.count >= maxAttempts) {
            log.warn("Account locked due to {} failed login attempts: {}", info.count, email);
            userRepository.findByEmail(email).ifPresent(user -> {
                user.setAccountLocked(true);
                user.setLockedUntil(Instant.now().plus(lockDuration));
                user.setFailedLoginCount(info.count);
                user.setUpdatedAt(Instant.now());
                userRepository.save(user);
            });
        }
    }

    /**
     * Reset attempt counter on successful login.
     */
    public void loginSucceeded(String email) {
        attempts.remove(email);
        userRepository.findByEmail(email).ifPresent(user -> {
            if (user.getFailedLoginCount() > 0 || user.isAccountLocked()) {
                user.setFailedLoginCount(0);
                user.setAccountLocked(false);
                user.setLockedUntil(null);
                user.setUpdatedAt(Instant.now());
                userRepository.save(user);
            }
        });
    }

    /**
     * Check if the account is currently locked.
     */
    public boolean isLocked(String email) {
        return userRepository.findByEmail(email)
                .map(User::isCurrentlyLocked)
                .orElse(false);
    }

    private record AttemptInfo(int count, Instant lastAttempt) {}
}
