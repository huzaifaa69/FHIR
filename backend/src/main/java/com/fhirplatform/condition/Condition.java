package com.fhirplatform.condition;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fhirplatform.patient.Patient;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "conditions")
public class Condition {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "fhir_id", unique = true)
    private String fhirId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    private String code;

    @Column(name = "display", columnDefinition = "TEXT")
    private String display;

    @Column(name = "clinical_status")
    private String clinicalStatus;

    @Column(name = "verification_status")
    private String verificationStatus;

    @Column(name = "onset_date")
    private Instant onsetDate;

    @Column(name = "recorded_date")
    private Instant recordedDate;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Condition() {}

    public Condition(String fhirId, Patient patient, String code, String display,
                     String clinicalStatus, String verificationStatus,
                     Instant onsetDate, Instant recordedDate) {
        this.fhirId = fhirId;
        this.patient = patient;
        this.code = code;
        this.display = display;
        this.clinicalStatus = clinicalStatus;
        this.verificationStatus = verificationStatus;
        this.onsetDate = onsetDate;
        this.recordedDate = recordedDate;
    }

    public UUID getId() { return id; }
    public String getFhirId() { return fhirId; }
    public Patient getPatient() { return patient; }
    public String getCode() { return code; }
    public String getDisplay() { return display; }
    public String getClinicalStatus() { return clinicalStatus; }
    public String getVerificationStatus() { return verificationStatus; }
    public Instant getOnsetDate() { return onsetDate; }
    public Instant getRecordedDate() { return recordedDate; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setCode(String code) { this.code = code; }
    public void setDisplay(String display) { this.display = display; }
    public void setClinicalStatus(String clinicalStatus) { this.clinicalStatus = clinicalStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public void setOnsetDate(Instant onsetDate) { this.onsetDate = onsetDate; }
    public void setRecordedDate(Instant recordedDate) { this.recordedDate = recordedDate; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
