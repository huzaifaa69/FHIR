package com.fhirplatform.ai;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fhirplatform.patient.Patient;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_summary_cache")
public class AiSummaryCache {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false, unique = true)
    private Patient patient;

    @Column(name = "records_hash", nullable = false, length = 64)
    private String recordsHash;

    @Column(name = "summary_json", nullable = false, columnDefinition = "TEXT")
    private String summaryJson;

    @Column(name = "audit_log_id")
    private UUID auditLogId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected AiSummaryCache() {}

    public AiSummaryCache(Patient patient, String recordsHash, String summaryJson, UUID auditLogId, Instant createdAt) {
        this.patient = patient;
        this.recordsHash = recordsHash;
        this.summaryJson = summaryJson;
        this.auditLogId = auditLogId;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public UUID getId() { return id; }
    public Patient getPatient() { return patient; }
    public String getRecordsHash() { return recordsHash; }
    public String getSummaryJson() { return summaryJson; }
    public UUID getAuditLogId() { return auditLogId; }
    public Instant getCreatedAt() { return createdAt; }

    public void setRecordsHash(String recordsHash) { this.recordsHash = recordsHash; }
    public void setSummaryJson(String summaryJson) { this.summaryJson = summaryJson; }
    public void setAuditLogId(UUID auditLogId) { this.auditLogId = auditLogId; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
