package com.fhirplatform.security;

import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientAuthorizationServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserPatientAssignmentRepository assignmentRepository;

    @Mock
    private PatientRepository patientRepository;

    private PatientAuthorizationService service;

    private User adminUser;
    private User staffUser;
    private User providerUser;
    private User basicUser;
    private Patient patientA;
    private Patient patientB;

    @BeforeEach
    void setUp() throws Exception {
        service = new PatientAuthorizationService(userRepository, assignmentRepository, patientRepository);

        adminUser = userWithRole("admin@test.com", "ADMIN");
        staffUser = userWithRole("staff@test.com", "STAFF");
        providerUser = userWithRole("provider@test.com", "PROVIDER");
        basicUser = userWithRole("user@test.com", "USER");

        patientA = patientWithId("mock-patient-1", "John", "Smith");
        patientB = patientWithId("mock-patient-2", "Jane", "Doe");
    }

    @Test
    void adminCanAccessAnyPatient() {
        when(userRepository.findByEmailWithRolesAndPermissions("admin@test.com"))
                .thenReturn(Optional.of(adminUser));

        assertDoesNotThrow(() -> service.checkAccess("admin@test.com", patientA));
        assertDoesNotThrow(() -> service.checkAccess("admin@test.com", patientB));
    }

    @Test
    void staffCanAccessOnlyAssignedPatientsWithoutLeakingPatientInfo() {
        when(userRepository.findByEmailWithRolesAndPermissions("staff@test.com"))
                .thenReturn(Optional.of(staffUser));
        when(assignmentRepository.existsByUserIdAndPatientId(staffUser.getId(), patientA.getId()))
                .thenReturn(true);
        when(assignmentRepository.existsByUserIdAndPatientId(staffUser.getId(), patientB.getId()))
                .thenReturn(false);

        assertDoesNotThrow(() -> service.checkAccess("staff@test.com", patientA));

        assertThatThrownBy(() -> service.checkAccess("staff@test.com", patientB))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access is denied")
                .hasMessageNotContaining("mock-patient-2")
                .hasMessageNotContaining("Jane")
                .hasMessageNotContaining("Doe");
    }

    @Test
    void providerCanAccessOnlyAssignedPatients() {
        when(userRepository.findByEmailWithRolesAndPermissions("provider@test.com"))
                .thenReturn(Optional.of(providerUser));
        when(assignmentRepository.existsByUserIdAndPatientId(providerUser.getId(), patientA.getId()))
                .thenReturn(true);
        when(assignmentRepository.existsByUserIdAndPatientId(providerUser.getId(), patientB.getId()))
                .thenReturn(false);

        assertDoesNotThrow(() -> service.checkAccess("provider@test.com", patientA));
        assertThatThrownBy(() -> service.checkAccess("provider@test.com", patientB))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access is denied");
    }

    @Test
    void basicUserHasNoClinicalAccess() {
        when(userRepository.findByEmailWithRolesAndPermissions("user@test.com"))
                .thenReturn(Optional.of(basicUser));

        assertThatThrownBy(() -> service.checkAccess("user@test.com", patientA))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access is denied");
    }

    @Test
    void unknownOrDisabledUserIsDenied() {
        when(userRepository.findByEmailWithRolesAndPermissions("ghost@test.com"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.checkAccess("ghost@test.com", patientA))
                .isInstanceOf(AccessDeniedException.class);

        staffUser.setEnabled(false);
        when(userRepository.findByEmailWithRolesAndPermissions("staff@test.com"))
                .thenReturn(Optional.of(staffUser));

        assertThatThrownBy(() -> service.checkAccess("staff@test.com", patientA))
                .isInstanceOf(AccessDeniedException.class);
    }

    private User userWithRole(String email, String roleName) throws Exception {
        User u = new User(email, "hash", "First", "Last");
        setField(u, "id", UUID.randomUUID());
        Role r = new Role(roleName, roleName);
        setField(r, "id", UUID.randomUUID());
        u.addRole(r);
        return u;
    }

    private Patient patientWithId(String fhirId, String first, String last) throws Exception {
        Patient p = new Patient(fhirId, first, last, LocalDate.of(1980, 1, 1), "male");
        setField(p, "id", UUID.randomUUID());
        return p;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
