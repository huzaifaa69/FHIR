package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.PatientContext.SourceReference;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class AiSummaryResponse {
    private UUID patientId;
    private String summary;
    private List<SourceReference> sources;
    private String generatedBy;
    private boolean grounded;
    private Instant generatedAt;

    public AiSummaryResponse() {}

    public AiSummaryResponse(UUID patientId, String summary, List<SourceReference> sources, String generatedBy, boolean grounded, Instant generatedAt) {
        this.patientId = patientId;
        this.summary = summary;
        this.sources = sources;
        this.generatedBy = generatedBy;
        this.grounded = grounded;
        this.generatedAt = generatedAt;
    }

    public UUID getPatientId() { return patientId; }
    public void setPatientId(UUID patientId) { this.patientId = patientId; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public List<SourceReference> getSources() { return sources; }
    public void setSources(List<SourceReference> sources) { this.sources = sources; }

    public String getGeneratedBy() { return generatedBy; }
    public void setGeneratedBy(String generatedBy) { this.generatedBy = generatedBy; }

    public boolean isGrounded() { return grounded; }
    public void setGrounded(boolean grounded) { this.grounded = grounded; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
}
