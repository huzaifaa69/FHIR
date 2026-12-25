package com.fhirplatform.allergy;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fhirplatform.patient.Patient;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "allergies")
public class Allergy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "fhir_id", unique = true)
    private String fhirId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @Column(name = "substance_code")
    private String substanceCode;

    @Column(name = "substance_display", columnDefinition = "TEXT")
    private String substanceDisplay;

    @Column(name = "clinical_status")
    private String clinicalStatus;

    private String criticality;

    @Column(name = "reaction_text", columnDefinition = "TEXT")
    private String reactionText;

    @Column(name = "recorded_date")
    private Instant recordedDate;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Allergy() {}

    public Allergy(String fhirId, Patient patient, String substanceCode, String substanceDisplay,
                   String clinicalStatus, String criticality, String reactionText, Instant recordedDate) {
        this.fhirId = fhirId;
        this.patient = patient;
        this.substanceCode = substanceCode;
        this.substanceDisplay = substanceDisplay;
        this.clinicalStatus = clinicalStatus;
        this.criticality = criticality;
        this.reactionText = reactionText;
        this.recordedDate = recordedDate;
    }

    public UUID getId() { return id; }
    public String getFhirId() { return fhirId; }
    public Patient getPatient() { return patient; }
    public String getSubstanceCode() { return substanceCode; }
    public String getSubstanceDisplay() { return substanceDisplay; }
    public String getClinicalStatus() { return clinicalStatus; }
    public String getCriticality() { return criticality; }
    public String getReactionText() { return reactionText; }
    public Instant getRecordedDate() { return recordedDate; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setSubstanceCode(String substanceCode) { this.substanceCode = substanceCode; }
    public void setSubstanceDisplay(String substanceDisplay) { this.substanceDisplay = substanceDisplay; }
    public void setClinicalStatus(String clinicalStatus) { this.clinicalStatus = clinicalStatus; }
    public void setCriticality(String criticality) { this.criticality = criticality; }
    public void setReactionText(String reactionText) { this.reactionText = reactionText; }
    public void setRecordedDate(Instant recordedDate) { this.recordedDate = recordedDate; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
