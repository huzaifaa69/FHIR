package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/patients")
@Tag(name = "AI Insights", description = "AI-assisted clinical record summarization")
@SecurityRequirement(name = "bearerAuth")
public class PatientAiController {

    private final PatientAiService patientAiService;
    private final LlmProvider llmProvider;
    private final AiAuditService aiAuditService;
    private final String model;

    public PatientAiController(PatientAiService patientAiService, LlmProvider llmProvider, AiAuditService aiAuditService, @org.springframework.beans.factory.annotation.Value("${ollama.model:llama3.1:8b}") String model) {
        this.patientAiService = patientAiService;
        this.llmProvider = llmProvider;
        this.aiAuditService = aiAuditService;
        this.model = model;
    }

    @PostMapping("/{id}/ai/summary")
    @Operation(summary = "Generate AI Patient Summary", description = "Generates a grounded clinical summary based on authorized patient records.")
    public ResponseEntity<?> generateSummary(
            @PathVariable UUID id,
            @RequestBody(required = false) AiSummaryRequest request,
            Authentication authentication) {

        String username = authentication != null ? authentication.getName() : "system";

        // Validate LLM availability early to fail gracefully
        if (!llmProvider.isAvailable()) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "AI service unavailable", null);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiError("AI service is currently unavailable."));
        }

        try {
            AiSummaryResponse response = patientAiService.generatePatientSummary(id, username, request);
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, true, null, response.getSources());
            return ResponseEntity.ok(response);
        } catch (AccessDeniedException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Access Denied: " + e.getMessage(), null);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new ApiError(e.getMessage()));
        } catch (IllegalArgumentException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Not Found: " + e.getMessage(), null);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError(e.getMessage()));
        } catch (LlmProviderException e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Provider Error: " + e.getMessage(), null);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiError("AI service encountered an error: " + e.getMessage()));
        } catch (Exception e) {
            aiAuditService.logAiAction(username, id, "GENERATE_SUMMARY", model, false, "Unexpected Error: " + e.getMessage(), null);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ApiError("An unexpected error occurred while generating AI summary."));
        }
    }

    // Basic inner class to represent standard error JSON
    record ApiError(String message) {}
}
