package com.fhirplatform.security;

import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Enforces database-backed patient-level access control.
 *
 * <ul>
 *   <li>ADMIN: access to all patients.</li>
 *   <li>STAFF and PROVIDER: access only to patients explicitly assigned in {@code user_patient_assignments}.</li>
 *   <li>USER (or any account without a clinical role): no clinical access.</li>
 * </ul>
 *
 * <p>All denial messages are intentionally generic so unassigned callers cannot infer
 * whether a patient exists or learn any patient attributes.</p>
 */
@Service
public class PatientAuthorizationService {

    private static final String ACCESS_DENIED_MESSAGE = "Access is denied";

    private final UserRepository userRepository;
    private final UserPatientAssignmentRepository assignmentRepository;
    private final PatientRepository patientRepository;

    public PatientAuthorizationService(UserRepository userRepository,
                                       UserPatientAssignmentRepository assignmentRepository,
                                       PatientRepository patientRepository) {
        this.userRepository = userRepository;
        this.assignmentRepository = assignmentRepository;
        this.patientRepository = patientRepository;
    }

    /**
     * Loads the authenticated user and validates they hold a clinical role (ADMIN, STAFF, or PROVIDER).
     */
    @Transactional(readOnly = true)
    public User requireClinicalUser(String username) {
        if (username == null || username.isBlank()) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }

        User user = userRepository.findByEmailWithRolesAndPermissions(username)
                .orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED_MESSAGE));

        if (!user.isEnabled()) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }

        Set<String> roleNames = roleNames(user);
        boolean hasClinicalRole = roleNames.contains("ADMIN")
                || roleNames.contains("STAFF")
                || roleNames.contains("PROVIDER");
        if (!hasClinicalRole) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
        return user;
    }

    public boolean isAdmin(User user) {
        return user != null && roleNames(user).contains("ADMIN");
    }

    /**
     * Loads the authenticated user and validates they hold the ADMIN role.
     */
    @Transactional(readOnly = true)
    public User requireAdmin(String username) {
        User user = requireClinicalUser(username);
        if (!isAdmin(user)) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
        return user;
    }

    /**
     * Verifies whether the authenticated user may access the patient with the given local UUID.
     */
    @Transactional(readOnly = true)
    public void checkAccess(String username, UUID patientId) {
        User user = requireClinicalUser(username);
        if (patientId == null) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
        if (isAdmin(user)) {
            return;
        }
        if (!assignmentRepository.existsByUserIdAndPatientId(user.getId(), patientId)) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
    }

    /**
     * Verifies whether the authenticated user may access the given Patient entity.
     */
    @Transactional(readOnly = true)
    public void checkAccess(String username, Patient patient) {
        if (patient == null || patient.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
        checkAccess(username, patient.getId());
    }

    /**
     * Verifies whether the authenticated user may access a patient identified by upstream FHIR ID.
     * For non-admins, returns 403 both when unassigned and when the FHIR ID is unknown,
     * preventing patient enumeration.
     */
    @Transactional(readOnly = true)
    public void checkAccessByFhirId(String username, String fhirId) {
        User user = requireClinicalUser(username);
        if (isAdmin(user)) {
            return;
        }
        if (fhirId == null || fhirId.isBlank()) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
        Optional<Patient> patientOpt = patientRepository.findByFhirId(fhirId);
        if (patientOpt.isEmpty() || !assignmentRepository.existsByUserIdAndPatientId(user.getId(), patientOpt.get().getId())) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
    }

    @Transactional
    public UserPatientAssignment assignPatient(UUID userId, UUID patientId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));

        return assignmentRepository.findByUserIdAndPatientId(userId, patientId)
                .orElseGet(() -> assignmentRepository.save(new UserPatientAssignment(user, patient)));
    }

    @Transactional
    public void unassignPatient(UUID userId, UUID patientId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }
        if (!patientRepository.existsById(patientId)) {
            throw new ResourceNotFoundException("Patient not found");
        }
        assignmentRepository.findByUserIdAndPatientId(userId, patientId)
                .ifPresent(assignmentRepository::delete);
    }

    private Set<String> roleNames(User user) {
        return user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toSet());
    }
}
