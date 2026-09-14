package com.fhirplatform.security;

import com.fhirplatform.patient.Patient;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class PatientAuthorizationServiceTest {

    private final PatientAuthorizationService service = new PatientAuthorizationService();

    @Test
    void testCrossPatientIsolation() {
        Patient patientA = new Patient("mock-patient-1", "John", "Doe", LocalDate.of(1980, 1, 1), "male");
        Patient patientB = new Patient("mock-patient-2", "Jane", "Doe", LocalDate.of(1990, 1, 1), "female");

        // Authorized user requests Patient A (Allowed)
        assertDoesNotThrow(() -> service.checkAccess("doctor.a@modmed.test", patientA));

        // Authorized user requests Patient B (Denied - Cross-patient Isolation)
        assertThatThrownBy(() -> service.checkAccess("doctor.a@modmed.test", patientB))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Cross-patient access denied");
                
        // Unauthorized user requests any patient (Denied)
        assertThatThrownBy(() -> service.checkAccess("unauthorized@modmed.test", patientA))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("User has no patient access permissions");
    }
}
