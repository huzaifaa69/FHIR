package com.fhirplatform.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fhirplatform.ai.LlmGenerationResult;
import com.fhirplatform.ai.PatientContext.SourceReference;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class AiSummaryResponse {
    public static final String STANDARD_DISCLAIMER =
            "AI-generated summary. Verify against the source records.";

    private UUID auditLogId;
    private UUID patientId;
    private String summary;
    private List<SummaryStatement> statements;
    private List<SourceReference> sources;
    private String generatedBy;
    private boolean grounded;
    private String disclaimer;
    private Instant generatedAt;
    private boolean cached;

    @JsonIgnore
    private LlmGenerationResult generationMetrics;

    public AiSummaryResponse() {
        this.disclaimer = STANDARD_DISCLAIMER;
    }

    public AiSummaryResponse(UUID patientId,
                             String summary,
                             List<SourceReference> sources,
                             String generatedBy,
                             boolean grounded,
                             Instant generatedAt) {
        this(null, patientId, summary, List.of(), sources, generatedBy, grounded, STANDARD_DISCLAIMER, generatedAt);
    }

    public AiSummaryResponse(UUID auditLogId,
                             UUID patientId,
                             String summary,
                             List<SummaryStatement> statements,
                             List<SourceReference> sources,
                             String generatedBy,
                             boolean grounded,
                             String disclaimer,
                             Instant generatedAt) {
        this.auditLogId = auditLogId;
        this.patientId = patientId;
        this.summary = summary;
        this.statements = statements;
        this.sources = sources;
        this.generatedBy = generatedBy;
        this.grounded = grounded;
        this.disclaimer = disclaimer != null ? disclaimer : STANDARD_DISCLAIMER;
        this.generatedAt = generatedAt;
    }

    public UUID getAuditLogId() { return auditLogId; }
    public void setAuditLogId(UUID auditLogId) { this.auditLogId = auditLogId; }

    public UUID getPatientId() { return patientId; }
    public void setPatientId(UUID patientId) { this.patientId = patientId; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public List<SummaryStatement> getStatements() { return statements; }
    public void setStatements(List<SummaryStatement> statements) { this.statements = statements; }

    public List<SourceReference> getSources() { return sources; }
    public void setSources(List<SourceReference> sources) { this.sources = sources; }

    public String getGeneratedBy() { return generatedBy; }
    public void setGeneratedBy(String generatedBy) { this.generatedBy = generatedBy; }

    public boolean isGrounded() { return grounded; }
    public void setGrounded(boolean grounded) { this.grounded = grounded; }

    public String getDisclaimer() { return disclaimer; }
    public void setDisclaimer(String disclaimer) { this.disclaimer = disclaimer; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }

    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }

    @JsonIgnore
    public LlmGenerationResult getGenerationMetrics() { return generationMetrics; }
    public void setGenerationMetrics(LlmGenerationResult generationMetrics) { this.generationMetrics = generationMetrics; }
}
