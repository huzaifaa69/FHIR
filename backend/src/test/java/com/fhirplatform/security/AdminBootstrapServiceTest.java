package com.fhirplatform.security;

import com.fhirplatform.security.dto.UserDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminBootstrapServiceTest {

    @Autowired
    private AdminBootstrapService bootstrapService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void clearUsers() {
        assignmentRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void bootstrapsFirstAdminAndRefusesSecondRun() {
        UserDto created = bootstrapService.bootstrapFirstAdmin(
                "pilot-admin@clinic.local", "VeryStrongClinicPass!2026", "Clinic", "Director");

        assertThat(created.email()).isEqualTo("pilot-admin@clinic.local");
        assertThat(created.roles()).containsExactly("ADMIN");

        User stored = userRepository.findByEmail("pilot-admin@clinic.local").orElseThrow();
        assertThat(passwordEncoder.matches("VeryStrongClinicPass!2026", stored.getPasswordHash())).isTrue();

        // Refuses to run again even with a different email because an ADMIN already exists
        assertThatThrownBy(() -> bootstrapService.bootstrapFirstAdmin(
                "second-admin@clinic.local", "AnotherStrongPass!2026", "Second", "Admin"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN account already exists");
    }

    @Test
    void rejectsWeakPasswordAndInvalidEmail() {
        assertThatThrownBy(() -> bootstrapService.bootstrapFirstAdmin(
                "admin@clinic.local", "short", "Clinic", "Admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 12 characters");

        assertThatThrownBy(() -> bootstrapService.bootstrapFirstAdmin(
                "not-an-email", "VeryStrongClinicPass!2026", "Clinic", "Admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid email");
    }
}
