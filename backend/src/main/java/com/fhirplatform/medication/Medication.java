package com.fhirplatform.medication;

import com.fhirplatform.patient.Patient;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "medications")
public class Medication {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "fhir_id", unique = true)
    private String fhirId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    private String status;

    private String intent;

    @Column(name = "medication_code")
    private String medicationCode;

    @Column(name = "medication_display")
    private String medicationDisplay;

    @Column(name = "dosage_instruction", columnDefinition = "TEXT")
    private String dosageInstruction;

    @Column(name = "authored_on")
    private Instant authoredOn;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Medication() {}

    public Medication(String fhirId, Patient patient, String status, String intent, String medicationCode,
                      String medicationDisplay, String dosageInstruction, Instant authoredOn) {
        this.fhirId = fhirId;
        this.patient = patient;
        this.status = status;
        this.intent = intent;
        this.medicationCode = medicationCode;
        this.medicationDisplay = medicationDisplay;
        this.dosageInstruction = dosageInstruction;
        this.authoredOn = authoredOn;
    }

    // Getters and Setters
    public UUID getId() { return id; }
    public String getFhirId() { return fhirId; }
    public Patient getPatient() { return patient; }
    public String getStatus() { return status; }
    public String getIntent() { return intent; }
    public String getMedicationCode() { return medicationCode; }
    public String getMedicationDisplay() { return medicationDisplay; }
    public String getDosageInstruction() { return dosageInstruction; }
    public Instant getAuthoredOn() { return authoredOn; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setStatus(String status) { this.status = status; }
    public void setIntent(String intent) { this.intent = intent; }
    public void setMedicationCode(String medicationCode) { this.medicationCode = medicationCode; }
    public void setMedicationDisplay(String medicationDisplay) { this.medicationDisplay = medicationDisplay; }
    public void setDosageInstruction(String dosageInstruction) { this.dosageInstruction = dosageInstruction; }
    public void setAuthoredOn(Instant authoredOn) { this.authoredOn = authoredOn; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
