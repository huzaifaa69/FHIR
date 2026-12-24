package com.fhirplatform.observation;

import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.patient.Patient;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "observations")
public class Observation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "fhir_id", unique = true)
    private String fhirId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id")
    private Encounter encounter;

    private String status;

    private String category;

    private String code;

    @Column(name = "code_display")
    private String codeDisplay;

    @Column(name = "obs_value", columnDefinition = "TEXT")
    private String value;

    private String unit;

    @Column(name = "effective_time")
    private Instant effectiveTime;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Observation() {}

    public Observation(String fhirId, Patient patient, Encounter encounter, String status, String category,
                       String code, String codeDisplay, String value, String unit, Instant effectiveTime) {
        this.fhirId = fhirId;
        this.patient = patient;
        this.encounter = encounter;
        this.status = status;
        this.category = category;
        this.code = code;
        this.codeDisplay = codeDisplay;
        this.value = value;
        this.unit = unit;
        this.effectiveTime = effectiveTime;
    }

    // Getters and Setters
    public UUID getId() { return id; }
    public String getFhirId() { return fhirId; }
    public Patient getPatient() { return patient; }
    public Encounter getEncounter() { return encounter; }
    public String getStatus() { return status; }
    public String getCategory() { return category; }
    public String getCode() { return code; }
    public String getCodeDisplay() { return codeDisplay; }
    public String getValue() { return value; }
    public String getUnit() { return unit; }
    public Instant getEffectiveTime() { return effectiveTime; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setStatus(String status) { this.status = status; }
    public void setCategory(String category) { this.category = category; }
    public void setCode(String code) { this.code = code; }
    public void setCodeDisplay(String codeDisplay) { this.codeDisplay = codeDisplay; }
    public void setValue(String value) { this.value = value; }
    public void setUnit(String unit) { this.unit = unit; }
    public void setEffectiveTime(Instant effectiveTime) { this.effectiveTime = effectiveTime; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
