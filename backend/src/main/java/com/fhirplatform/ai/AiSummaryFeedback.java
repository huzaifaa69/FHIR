package com.fhirplatform.ai;

import com.fhirplatform.patient.Patient;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Pilot-evaluation clinician feedback marking an AI summary as accurate or inaccurate.
 * Intentionally stores no patient clinical text or summary text.
 */
@Entity
@Table(name = "ai_summary_feedback")
public class AiSummaryFeedback {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "audit_log_id")
    private UUID auditLogId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @Column(name = "user_email", nullable = false)
    private String userEmail;

    @Column(nullable = false)
    private boolean accurate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AiSummaryFeedback() {}

    public AiSummaryFeedback(UUID auditLogId, Patient patient, String userEmail, boolean accurate) {
        this.auditLogId = auditLogId;
        this.patient = patient;
        this.userEmail = userEmail;
        this.accurate = accurate;
    }

    public UUID getId() { return id; }
    public UUID getAuditLogId() { return auditLogId; }
    public Patient getPatient() { return patient; }
    public String getUserEmail() { return userEmail; }
    public boolean isAccurate() { return accurate; }
    public Instant getCreatedAt() { return createdAt; }
}
