package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.AiAuditLogResponse;
import com.fhirplatform.ai.dto.AiSummaryFeedbackRequest;
import com.fhirplatform.ai.dto.AiSummaryFeedbackResponse;
import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import com.fhirplatform.ai.dto.AiSummaryStatusResponse;
import com.fhirplatform.common.exception.ConsentRequiredException;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/patients")
@Tag(name = "AI Insights", description = "AI-assisted clinical record summarization")
@SecurityRequirement(name = "bearerAuth")
public class PatientAiController {

    private final PatientAiService patientAiService;
    private final AiSummaryAsyncService asyncSummaryService;
    private final AiAuditService aiAuditService;
    private final String model;

    public PatientAiController(PatientAiService patientAiService,
                               AiSummaryAsyncService asyncSummaryService,
                               AiAuditService aiAuditService,
                               @Value("${ollama.model:llama3.1:8b}") String model) {
        this.patientAiService = patientAiService;
        this.asyncSummaryService = asyncSummaryService;
        this.aiAuditService = aiAuditService;
        this.model = model;
    }

    @PostMapping("/{id}/ai/summary")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Generate AI Patient Summary", description = "Generates a grounded clinical summary based on authorized patient records.")
    public ResponseEntity<?> generateSummary(
            @PathVariable UUID id,
            @RequestBody(required = false) AiSummaryRequest request,
            Authentication authentication) {

        String username = authentication != null ? authentication.getName() : "system";

        try {
            AiSummaryResponse response = patientAiService.generatePatientSummary(id, username, request);
            String auditModel = (response.getGeneratedBy() != null && !response.getGeneratedBy().startsWith("Ollama"))
                    ? response.getGeneratedBy()
                    : model;
            AiAuditLog auditLog = response.getGenerationMetrics() != null
                    ? aiAuditService.logAiAction(
                            username, id, "GENERATE_SUMMARY", auditModel, true, null,
                            response.getSources(), response.getGenerationMetrics())
                    : aiAuditService.logAiAction(
                            username, id, "GENERATE_SUMMARY", auditModel, true, null, response.getSources());
            if (auditLog != null) {
                response.setAuditLogId(auditLog.getId());
            }
            return ResponseEntity.ok(response);
        } catch (ConsentRequiredException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Consent Required", null);
            throw e;
        } catch (AccessDeniedException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Access Denied", null);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new ApiError("Access is denied"));
        } catch (ResourceNotFoundException | IllegalArgumentException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Not Found", null);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError("Resource not found"));
        } catch (LlmProviderException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Provider Error", null);
            String msg = "AI service is currently unavailable.".equals(e.getMessage())
                    ? e.getMessage()
                    : "AI service encountered an error: " + e.getMessage();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiError(msg));
        } catch (Exception e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Unexpected Error", null);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ApiError("An unexpected error occurred while generating AI summary."));
        }
    }

    @PostMapping("/{id}/ai/summary/start")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Start or Retrieve Cached AI Summary", description = "Returns 200 with cached summary if current records match cache; otherwise queues background generation on the single-worker queue and returns 202 pending.")
    public ResponseEntity<?> startSummary(
            @PathVariable UUID id,
            @RequestBody(required = false) AiSummaryRequest request,
            Authentication authentication) {

        String username = authentication != null ? authentication.getName() : "system";
        try {
            AiSummaryAsyncService.StartOutcome outcome = asyncSummaryService.startSummary(id, username, request);
            if (outcome.cacheHit()) {
                return ResponseEntity.ok(outcome.response());
            }
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(outcome.response());
        } catch (ConsentRequiredException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Consent Required", null);
            throw e;
        } catch (AccessDeniedException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Access Denied", null);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new ApiError("Access is denied"));
        } catch (ResourceNotFoundException | IllegalArgumentException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Not Found", null);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError("Resource not found"));
        }
    }

    @GetMapping("/{id}/ai/summary/status")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get AI Summary Job Status", description = "Returns pending, ready (with summary), failed (generic error), or idle status for an authorized patient.")
    public ResponseEntity<?> getSummaryStatus(
            @PathVariable UUID id,
            @RequestParam(required = false) String question,
            Authentication authentication) {

        String username = authentication != null ? authentication.getName() : "system";
        try {
            AiSummaryStatusResponse statusResponse = asyncSummaryService.getSummaryStatus(id, username, question);
            return ResponseEntity.ok(statusResponse);
        } catch (ConsentRequiredException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Consent Required", null);
            throw e;
        } catch (AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new ApiError("Access is denied"));
        } catch (ResourceNotFoundException | IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError("Resource not found"));
        }
    }

    @PostMapping("/{id}/ai/summary/feedback")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Submit AI Summary Accuracy Feedback", description = "Records whether a clinician marked a generated summary as accurate or inaccurate for pilot evaluation.")
    public ResponseEntity<AiSummaryFeedbackResponse> submitFeedback(
            @PathVariable UUID id,
            @Valid @RequestBody AiSummaryFeedbackRequest request,
            Authentication authentication) {
        String username = authentication != null ? authentication.getName() : "system";
        AiSummaryFeedbackResponse saved = patientAiService.recordFeedback(id, username, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping("/{id}/ai/audit-logs/{auditLogId}")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get AI Summary Audit Metadata", description = "Returns metadata-only token count, duration, and truncation metrics for a summary audit record (never exposes PHI).")
    public ResponseEntity<AiAuditLogResponse> getAuditLogMetadata(
            @PathVariable UUID id,
            @PathVariable UUID auditLogId,
            Authentication authentication) {
        String username = authentication != null ? authentication.getName() : "system";
        return ResponseEntity.ok(patientAiService.getAuditLogMetadata(id, username, auditLogId));
    }

    record ApiError(String message) {}
}
