package com.fhirplatform.ai;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiAuditLogTest {

    @Test
    void testAuditLogDoesNotStorePHI() {
        AiAuditLogRepository repo = mock(AiAuditLogRepository.class);
        when(repo.save(any(AiAuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        List<PatientContext.SourceReference> sources = List.of(
                new PatientContext.SourceReference("Encounter", "fhir-enc-1", "2024-05-01"),
                new PatientContext.SourceReference("Observation", "fhir-obs-1", "2024-05-01")
        );

        AiAuditService service = new AiAuditService(repo);
        UUID patientId = UUID.randomUUID();
        service.logAiAction("provider@demo.com", patientId, "GENERATE_SUMMARY", "llama3.1:8b", true, null, sources);

        ArgumentCaptor<AiAuditLog> captor = ArgumentCaptor.forClass(AiAuditLog.class);
        verify(repo).save(captor.capture());

        AiAuditLog saved = captor.getValue();
        assertThat(saved.getSourceReferences()).isEqualTo("Encounter/fhir-enc-1,Observation/fhir-obs-1");
        assertThat(saved.getSourceReferences()).doesNotContain("John Doe");
        assertThat(saved.getErrorMessage()).isNull();
    }

    @Test
    void populatesMetricsAndMarksNotTruncatedWhenBelowNumCtx() {
        AiAuditLogRepository repo = mock(AiAuditLogRepository.class);
        when(repo.save(any(AiAuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        AiAuditService service = new AiAuditService(repo);
        UUID patientId = UUID.randomUUID();
        LlmGenerationResult metrics = new LlmGenerationResult("Sensitive clinical summary", 2100, 320, 45_200L, 8192);

        AiAuditLog saved = service.logAiAction(
                "provider@demo.com", patientId, "GENERATE_SUMMARY", "llama3.1:8b", true, null, List.of(), metrics);

        assertThat(saved.getPromptEvalCount()).isEqualTo(2100);
        assertThat(saved.getEvalCount()).isEqualTo(320);
        assertThat(saved.getDurationMs()).isEqualTo(45_200L);
        assertThat(saved.getNumCtx()).isEqualTo(8192);
        assertThat(saved.getPromptTruncated()).isFalse();
        assertThat(saved.getSourceReferences()).doesNotContain("Sensitive clinical summary");
    }

    @Test
    void setsPromptTruncatedTrueAndLogsWarnWhenPromptReachesNumCtx() {
        AiAuditLogRepository repo = mock(AiAuditLogRepository.class);
        when(repo.save(any(AiAuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        Logger auditLogger = (Logger) LoggerFactory.getLogger(AiAuditService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        auditLogger.addAppender(appender);

        try {
            AiAuditService service = new AiAuditService(repo);
            UUID patientId = UUID.randomUUID();
            LlmGenerationResult metrics = new LlmGenerationResult("Summary text", 8192, 180, 91_000L, 8192);

            AiAuditLog saved = service.logAiAction(
                    "provider@demo.com", patientId, "GENERATE_SUMMARY", "llama3.1:8b", true, null, List.of(), metrics);

            assertThat(saved.getPromptEvalCount()).isEqualTo(8192);
            assertThat(saved.getNumCtx()).isEqualTo(8192);
            assertThat(saved.getPromptTruncated()).isTrue();
            assertThat(appender.list)
                    .anyMatch(e -> e.getLevel() == Level.WARN
                            && e.getFormattedMessage().contains("prompt_eval_count=8192")
                            && e.getFormattedMessage().contains("num_ctx=8192")
                            && !e.getFormattedMessage().contains("Summary text"));
        } finally {
            auditLogger.detachAppender(appender);
        }
    }
}
