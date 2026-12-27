package com.fhirplatform.patient;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "patient_consents")
public class PatientConsent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false, unique = true)
    private Patient patient;

    @Column(name = "consent_recorded", nullable = false)
    private boolean consentRecorded;

    @Column(name = "consent_date")
    private Instant consentDate;

    @Column(name = "recorded_by")
    private String recordedBy;

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected PatientConsent() {}

    public PatientConsent(Patient patient, boolean consentRecorded, Instant consentDate, String recordedBy, String note) {
        this.patient = patient;
        this.consentRecorded = consentRecorded;
        this.consentDate = consentDate;
        this.recordedBy = recordedBy;
        this.note = note;
    }

    public UUID getId() { return id; }
    public Patient getPatient() { return patient; }
    public boolean isConsentRecorded() { return consentRecorded; }
    public Instant getConsentDate() { return consentDate; }
    public String getRecordedBy() { return recordedBy; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setConsentRecorded(boolean consentRecorded) { this.consentRecorded = consentRecorded; }
    public void setConsentDate(Instant consentDate) { this.consentDate = consentDate; }
    public void setRecordedBy(String recordedBy) { this.recordedBy = recordedBy; }
    public void setNote(String note) { this.note = note; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
