package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.AiPrewarmRequest;
import com.fhirplatform.ai.dto.AiPrewarmResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/ai/summaries")
@Tag(name = "Admin - AI Summary Prewarm", description = "Administrator API to pre-generate and cache patient AI summaries")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAiController {

    private final AiSummaryAsyncService asyncSummaryService;

    public AdminAiController(AiSummaryAsyncService asyncSummaryService) {
        this.asyncSummaryService = asyncSummaryService;
    }

    @PostMapping("/prewarm")
    @Operation(summary = "Prewarm AI summary cache", description = "Queues background AI summaries for all patients or the specified list of patient IDs.")
    public ResponseEntity<AiPrewarmResponse> prewarm(
            @RequestBody(required = false) AiPrewarmRequest request,
            Authentication authentication) {
        String username = authentication != null ? authentication.getName() : "admin";
        AiPrewarmResponse response = asyncSummaryService.prewarmSummaries(username, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }
}
