package com.fhirplatform.security;

import com.fhirplatform.security.dto.UserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-time production bootstrap service that creates the initial {@code ADMIN} account
 * from environment variables and strictly refuses to run if any {@code ADMIN} already exists.
 */
@Service
public class AdminBootstrapService {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapService.class);
    public static final int MIN_PASSWORD_LENGTH = 12;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapService(UserRepository userRepository,
                                 RoleRepository roleRepository,
                                 PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserDto bootstrapFirstAdmin(String email, String rawPassword, String firstName, String lastName) {
        if (userRepository.countByRoleName("ADMIN") > 0) {
            throw new IllegalStateException("Bootstrap refused: an ADMIN account already exists.");
        }

        if (email == null || email.isBlank() || !email.contains("@")) {
            throw new IllegalArgumentException("BOOTSTRAP_ADMIN_EMAIL must be a valid email address.");
        }
        String normalizedEmail = email.trim().toLowerCase();

        if (rawPassword == null || rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "BOOTSTRAP_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters.");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException("Bootstrap refused: a user with that email already exists.");
        }

        Role adminRole = ensureRole("ADMIN", "Full system administration");
        ensureRole("PROVIDER", "Healthcare provider — assigned clinical data access");
        ensureRole("STAFF", "Support staff — assigned clinical data access");
        ensureRole("USER", "Default unprivileged account — no clinical access");

        String safeFirst = (firstName != null && !firstName.isBlank()) ? firstName.trim() : "Clinic";
        String safeLast = (lastName != null && !lastName.isBlank()) ? lastName.trim() : "Admin";

        User admin = new User(normalizedEmail, passwordEncoder.encode(rawPassword), safeFirst, safeLast);
        admin.addRole(adminRole);
        User saved = userRepository.save(admin);

        log.info("Successfully bootstrapped first ADMIN account for email={}", normalizedEmail);
        return UserDto.fromEntity(saved);
    }

    private Role ensureRole(String name, String description) {
        return roleRepository.findByName(name)
                .orElseGet(() -> roleRepository.save(new Role(name, description)));
    }
}
