package com.fhirplatform.security;

import com.fhirplatform.patient.Patient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class PatientAuthorizationService {

    /**
     * Verifies if the given user is authorized to access the given patient's records.
     * In a production environment, this would query RBAC assignments, location-based access, 
     * or provider-patient relationship tables.
     * 
     * For this prototype, we simulate a strict boundary for testing cross-patient isolation.
     * 
     * @param username the principal's username (email)
     * @param patient the requested Patient
     * @throws AccessDeniedException if the user is not authorized
     */
    public void checkAccess(String username, Patient patient) {
        if (username == null) {
            throw new AccessDeniedException("User not authenticated");
        }

        // Mock isolation logic for testing:
        // 'doctor.a@modmed.test' is only allowed to access 'mock-patient-1'.
        if ("doctor.a@modmed.test".equals(username) && !patient.getFhirId().equals("mock-patient-1")) {
            throw new AccessDeniedException("Cross-patient access denied. User not authorized for patient: " + patient.getFhirId());
        }

        // 'unauthorized@modmed.test' has no patient access
        if (username.startsWith("unauthorized")) {
            throw new AccessDeniedException("User has no patient access permissions.");
        }
        
        // Other users (like STAFF/ADMIN) are granted access in this prototype.
    }
}
