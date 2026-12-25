package com.fhirplatform.security;

import com.fhirplatform.clinical.ClinicalService;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.patient.PatientSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Seeds application roles, synthetic demo users, synthetic demo patients, and
 * initial user-patient assignments ONLY when the {@code dev} or {@code demo} profile is active.
 * Never executes in {@code prod}.
 */
@Component
@Profile({"dev", "demo"})
public class DemoDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public static final List<String> OPD_DEMO_PATIENT_IDS = List.of(
            "opd-patient-1",
            "opd-patient-2",
            "opd-patient-3",
            "opd-patient-4",
            "opd-patient-5",
            "opd-patient-6",
            "opd-patient-7",
            "opd-patient-8"
    );

    /**
     * BCrypt (cost 10) hash of "Demo123!" for local dev/demo accounts only.
     */
    public static final String DEMO_PASSWORD_HASH =
            "$2a$10$iDL8GNBGKJyRj05bAJLpAuwZlhOBU1y4RZxpGHScqxYruo9JlKzjO";

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PatientRepository patientRepository;
    private final UserPatientAssignmentRepository assignmentRepository;
    private final PatientSyncService patientSyncService;
    private final ClinicalService clinicalService;
    private final String fhirProvider;

    public DemoDataSeeder(RoleRepository roleRepository,
                          UserRepository userRepository,
                          PatientRepository patientRepository,
                          UserPatientAssignmentRepository assignmentRepository,
                          PatientSyncService patientSyncService,
                          ClinicalService clinicalService,
                          @Value("${fhir.provider:mock}") String fhirProvider) {
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.patientRepository = patientRepository;
        this.assignmentRepository = assignmentRepository;
        this.patientSyncService = patientSyncService;
        this.clinicalService = clinicalService;
        this.fhirProvider = fhirProvider;
    }

    @Override
    @Transactional
    public void run(String... args) {
        Role adminRole = ensureRole("ADMIN", "Full system administration");
        Role providerRole = ensureRole("PROVIDER", "Healthcare provider — assigned clinical data access");
        Role staffRole = ensureRole("STAFF", "Support staff — assigned clinical data access");
        Role userRole = ensureRole("USER", "Default unprivileged account — no clinical access");

        ensureDemoUser("admin@demo.com", "System", "Admin", adminRole);
        User provider = ensureDemoUser("provider@demo.com", "Jordan", "Lee", providerRole);
        User staff = ensureDemoUser("staff@demo.com", "Casey", "Morgan", staffRole);
        ensureDemoUser("user@demo.com", "Alex", "Pending", userRole);

        if ("mock".equalsIgnoreCase(fhirProvider)) {
            Patient p1 = ensureDemoPatient("mock-patient-1", "John", "Smith", LocalDate.of(1970, 1, 1), "male");
            Patient p2 = ensureDemoPatient("mock-patient-2", "Jane", "Doe", LocalDate.of(1985, 5, 15), "female");
            ensureDemoPatient("mock-patient-3", "Alex", "Rivera", LocalDate.of(1992, 9, 20), "other");

            ensureAssignment(provider, p1);
            ensureAssignment(provider, p2);
            ensureAssignment(staff, p1);

            for (int i = 0; i < OPD_DEMO_PATIENT_IDS.size(); i++) {
                String opdFhirId = OPD_DEMO_PATIENT_IDS.get(i);
                Patient synced = patientSyncService.syncPatient(opdFhirId);
                clinicalService.syncClinicalData(synced.getId());
                ensureAssignment(provider, synced);
                if (i < 4) {
                    ensureAssignment(staff, synced);
                }
            }

            log.info("Seeded dev/demo roles, demo accounts, mock patients, 8 synthetic Hyderabad OPD patients + clinical data, and patient assignments");
        } else {
            log.info("Seeded dev/demo roles and demo accounts (skipping mock patients because fhir.provider={})", fhirProvider);
        }
    }

    private Role ensureRole(String name, String description) {
        return roleRepository.findByName(name)
                .orElseGet(() -> roleRepository.save(new Role(name, description)));
    }

    private User ensureDemoUser(String email, String firstName, String lastName, Role role) {
        return userRepository.findByEmail(email).orElseGet(() -> {
            User user = new User(email, DEMO_PASSWORD_HASH, firstName, lastName);
            user.addRole(role);
            return userRepository.save(user);
        });
    }

    private Patient ensureDemoPatient(String fhirId, String firstName, String lastName, LocalDate dob, String gender) {
        return patientRepository.findByFhirId(fhirId)
                .orElseGet(() -> patientRepository.save(new Patient(fhirId, firstName, lastName, dob, gender)));
    }

    private void ensureAssignment(User user, Patient patient) {
        if (!assignmentRepository.existsByUserIdAndPatientId(user.getId(), patient.getId())) {
            assignmentRepository.save(new UserPatientAssignment(user, patient));
        }
    }
}
