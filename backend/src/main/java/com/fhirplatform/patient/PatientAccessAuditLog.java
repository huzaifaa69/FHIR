package com.fhirplatform.patient;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Metadata-only audit trail recording who viewed, updated consent for, or deleted a patient.
 * Never stores patient names, FHIR resource IDs, clinical text, or PHI.
 */
@Entity
@Table(name = "patient_access_audit_logs")
public class PatientAccessAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_email", nullable = false)
    private String userEmail;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(nullable = false)
    private String action;

    @Column(nullable = false)
    private String outcome;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected PatientAccessAuditLog() {}

    public PatientAccessAuditLog(String userEmail, UUID patientId, String action, String outcome) {
        this.userEmail = userEmail;
        this.patientId = patientId;
        this.action = action;
        this.outcome = outcome;
    }

    public UUID getId() { return id; }
    public String getUserEmail() { return userEmail; }
    public UUID getPatientId() { return patientId; }
    public String getAction() { return action; }
    public String getOutcome() { return outcome; }
    public Instant getCreatedAt() { return createdAt; }
}
