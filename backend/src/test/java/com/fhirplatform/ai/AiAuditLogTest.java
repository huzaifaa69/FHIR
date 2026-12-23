package com.fhirplatform.ai;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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
}
