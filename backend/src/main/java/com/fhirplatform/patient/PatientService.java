package com.fhirplatform.patient;

import com.fhirplatform.allergy.AllergyRepository;
import com.fhirplatform.encounter.EncounterRepository;
import com.fhirplatform.patient.dto.PatientListItemDto;
import com.fhirplatform.security.PatientAuthorizationService;
import com.fhirplatform.security.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Service for local CRUD and business logic related to patients.
 * Enforces database-backed patient-level authorization before returning any patient record.
 */
@Service
public class PatientService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "lastName", "firstName", "birthDate", "fhirId", "gender", "active", "createdAt"
    );
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("lastName"),
            Sort.Order.asc("firstName")
    );

    private final PatientRepository patientRepository;
    private final PatientSyncService patientSyncService;
    private final PatientAuthorizationService authorizationService;
    private final AllergyRepository allergyRepository;
    private final EncounterRepository encounterRepository;
    private final PatientConsentRepository consentRepository;
    private final PatientConsentService consentService;
    private final PatientAccessAuditService accessAuditService;

    public PatientService(PatientRepository patientRepository,
                          PatientSyncService patientSyncService,
                          PatientAuthorizationService authorizationService,
                          AllergyRepository allergyRepository,
                          EncounterRepository encounterRepository,
                          PatientConsentRepository consentRepository,
                          PatientConsentService consentService,
                          PatientAccessAuditService accessAuditService) {
        this.patientRepository = patientRepository;
        this.patientSyncService = patientSyncService;
        this.authorizationService = authorizationService;
        this.allergyRepository = allergyRepository;
        this.encounterRepository = encounterRepository;
        this.consentRepository = consentRepository;
        this.consentService = consentService;
        this.accessAuditService = accessAuditService;
    }

    /**
     * Gets a patient by local UUID after verifying patient-level access, pilot consent,
     * and recording a metadata-only patient view audit entry.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientById(String username, UUID id) {
        authorizationService.checkAccess(username, id);
        consentService.enforceConsentIfRequired(username, id, "VIEW_PATIENT");
        Optional<Patient> found = patientRepository.findById(id);
        if (found.isPresent()) {
            accessAuditService.record(username, id, "VIEW_PATIENT", "ALLOWED");
        }
        return found;
    }

    /**
     * Gets a patient by FHIR ID after verifying patient-level access, pilot consent,
     * and recording a metadata-only patient view audit entry.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientByFhirId(String username, String fhirId) {
        authorizationService.checkAccessByFhirId(username, fhirId);
        Optional<Patient> found = patientRepository.findByFhirId(fhirId);
        if (found.isPresent()) {
            UUID patientId = found.get().getId();
            consentService.enforceConsentIfRequired(username, patientId, "VIEW_PATIENT");
            accessAuditService.record(username, patientId, "VIEW_PATIENT", "ALLOWED");
        }
        return found;
    }

    /**
     * Gets patients accessible to the authenticated user with pagination.
     * ADMIN receives all patients; STAFF and PROVIDER receive only assigned patients.
     */
    @Transactional(readOnly = true)
    public Page<Patient> getAllPatients(String username, Pageable pageable) {
        return getAllPatients(username, null, pageable);
    }

    /**
     * Gets patients accessible to the authenticated user with optional case-insensitive name/ID search.
     */
    @Transactional(readOnly = true)
    public Page<Patient> getAllPatients(String username, String search, Pageable pageable) {
        User user = authorizationService.requireClinicalUser(username);
        Pageable sanitized = sanitizePageable(pageable);
        String trimmed = search != null ? search.trim() : "";

        if (authorizationService.isAdmin(user)) {
            return trimmed.isEmpty()
                    ? patientRepository.findAll(sanitized)
                    : patientRepository.searchAll(trimmed, sanitized);
        }
        return trimmed.isEmpty()
                ? patientRepository.findAssignedToUser(user.getId(), sanitized)
                : patientRepository.searchAssignedToUser(user.getId(), trimmed, sanitized);
    }

    /**
     * Gets an enriched patient list page including batch-computed allergy counts and last visit date.
     */
    @Transactional(readOnly = true)
    public Page<PatientListItemDto> getPatientList(String username, String search, Pageable pageable) {
        Page<Patient> page = getAllPatients(username, search, pageable);
        List<Patient> content = page.getContent();
        if (content.isEmpty()) {
            return page.map(p -> PatientListItemDto.from(p, 0L, 0L, null, false));
        }

        List<UUID> patientIds = content.stream().map(Patient::getId).toList();

        Map<UUID, Long> allergyCounts = new HashMap<>();
        Map<UUID, Long> highAllergyCounts = new HashMap<>();
        for (Object[] row : allergyRepository.countAllergiesByPatientIds(patientIds)) {
            UUID pid = (UUID) row[0];
            long total = row[1] instanceof Number n ? n.longValue() : 0L;
            long high = row[2] instanceof Number n ? n.longValue() : 0L;
            allergyCounts.put(pid, total);
            highAllergyCounts.put(pid, high);
        }

        Map<UUID, Instant> lastVisitDates = new HashMap<>();
        for (Object[] row : encounterRepository.findLastVisitDatesByPatientIds(patientIds)) {
            UUID pid = (UUID) row[0];
            Instant latest = row[1] instanceof Instant inst ? inst : null;
            if (latest != null) {
                lastVisitDates.put(pid, latest);
            }
        }

        Set<UUID> consentedIds = new HashSet<>(consentRepository.findConsentedPatientIds(patientIds));

        return page.map(p -> PatientListItemDto.from(
                p,
                allergyCounts.getOrDefault(p.getId(), 0L),
                highAllergyCounts.getOrDefault(p.getId(), 0L),
                lastVisitDates.get(p.getId()),
                consentedIds.contains(p.getId())
        ));
    }

    /**
     * Forces a sync for a specific patient by FHIR ID after verifying patient-level access.
     */
    @Transactional
    public Patient forceSync(String username, String fhirId) {
        authorizationService.checkAccessByFhirId(username, fhirId);
        return patientSyncService.syncPatient(fhirId);
    }

    /**
     * Forces a bulk sync of the master patient index from the FHIR provider (ADMIN only).
     */
    @Transactional
    public int forceSyncAll(String username) {
        authorizationService.requireAdmin(username);
        return patientSyncService.syncAllPatients();
    }

    private Pageable sanitizePageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, 20, DEFAULT_SORT);
        }
        List<Sort.Order> validOrders = pageable.getSort().stream()
                .filter(order -> ALLOWED_SORT_FIELDS.contains(order.getProperty()))
                .toList();
        Sort sort = validOrders.isEmpty() ? DEFAULT_SORT : Sort.by(validOrders);
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
