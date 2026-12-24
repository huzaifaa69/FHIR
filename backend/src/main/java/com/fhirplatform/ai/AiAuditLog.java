package com.fhirplatform.ai;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_audit_logs")
public class AiAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_email", nullable = false)
    private String userEmail;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(nullable = false)
    private String action; // e.g., "GENERATE_SUMMARY"

    @Column(nullable = false)
    private String model;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "error_message")
    private String errorMessage;

    // Store references as a comma-separated list of IDs, ensuring we do NOT log PHI text
    @Column(name = "source_references", length = 2000)
    private String sourceReferences;

    @Column(name = "prompt_eval_count")
    private Integer promptEvalCount;

    @Column(name = "eval_count")
    private Integer evalCount;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "num_ctx")
    private Integer numCtx;

    @Column(name = "prompt_truncated")
    private Boolean promptTruncated;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AiAuditLog() {}

    public AiAuditLog(String userEmail, UUID patientId, String action, String model, boolean success, String errorMessage, String sourceReferences) {
        this.userEmail = userEmail;
        this.patientId = patientId;
        this.action = action;
        this.model = model;
        this.success = success;
        this.errorMessage = errorMessage;
        this.sourceReferences = sourceReferences;
    }

    public UUID getId() { return id; }
    public String getUserEmail() { return userEmail; }
    public UUID getPatientId() { return patientId; }
    public String getAction() { return action; }
    public String getModel() { return model; }
    public boolean isSuccess() { return success; }
    public String getErrorMessage() { return errorMessage; }
    public String getSourceReferences() { return sourceReferences; }
    public Integer getPromptEvalCount() { return promptEvalCount; }
    public Integer getEvalCount() { return evalCount; }
    public Long getDurationMs() { return durationMs; }
    public Integer getNumCtx() { return numCtx; }
    public Boolean getPromptTruncated() { return promptTruncated; }
    public Instant getCreatedAt() { return createdAt; }

    public void setPromptEvalCount(Integer promptEvalCount) { this.promptEvalCount = promptEvalCount; }
    public void setEvalCount(Integer evalCount) { this.evalCount = evalCount; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public void setNumCtx(Integer numCtx) { this.numCtx = numCtx; }
    public void setPromptTruncated(Boolean promptTruncated) { this.promptTruncated = promptTruncated; }
}
