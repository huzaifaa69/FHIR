package com.fhirplatform.ai;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OllamaLlmProviderTest {

    @Test
    @SuppressWarnings("unchecked")
    void generateTextSendsConfiguredTemperatureAndNumCtxOptions() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(eq("http://localhost:11434/api/generate"), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("response", "Summary output")));

        OllamaLlmProvider provider = new OllamaLlmProvider(
                restTemplate, "http://localhost:11434", "llama3.1:8b", 0.1, 8192);

        String result = provider.generateText("test prompt");

        assertThat(result).isEqualTo("Summary output");

        ArgumentCaptor<HttpEntity<Map<String, Object>>> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(eq("http://localhost:11434/api/generate"), captor.capture(), eq(Map.class));

        Map<String, Object> body = captor.getValue().getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("model")).isEqualTo("llama3.1:8b");
        assertThat(body.get("prompt")).isEqualTo("test prompt");
        assertThat(body.get("stream")).isEqualTo(false);

        Map<String, Object> options = (Map<String, Object>) body.get("options");
        assertThat(options).isNotNull();
        assertThat(options.get("temperature")).isEqualTo(0.1);
        assertThat(options.get("num_ctx")).isEqualTo(8192);
        assertThat(options.get("num_predict")).isEqualTo(700);
    }

    @Test
    @SuppressWarnings("unchecked")
    void generateSendsConfiguredNumPredictOption() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(eq("http://localhost:11434/api/generate"), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("response", "Capped summary")));

        OllamaLlmProvider provider = new OllamaLlmProvider(
                restTemplate, "http://localhost:11434", "llama3.1:8b", 0.1, 8192, 512);

        LlmGenerationResult result = provider.generate("short prompt");

        assertThat(result.text()).isEqualTo("Capped summary");

        ArgumentCaptor<HttpEntity<Map<String, Object>>> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(eq("http://localhost:11434/api/generate"), captor.capture(), eq(Map.class));

        Map<String, Object> options = (Map<String, Object>) captor.getValue().getBody().get("options");
        assertThat(options).isNotNull();
        assertThat(options.get("num_predict")).isEqualTo(512);
    }

    @Test
    @SuppressWarnings("unchecked")
    void generateExtractsOllamaTokenAndDurationMetrics() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        Map<String, Object> ollamaBody = Map.of(
                "response", "- Blood pressure is 120/80 mmHg [Observation/1].",
                "prompt_eval_count", 1842,
                "eval_count", 215,
                "total_duration", 12_345_000_000L
        );
        when(restTemplate.postForEntity(eq("http://localhost:11434/api/generate"), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(ollamaBody));

        OllamaLlmProvider provider = new OllamaLlmProvider(
                restTemplate, "http://localhost:11434", "llama3.1:8b", 0.1, 8192);

        LlmGenerationResult result = provider.generate("clinical prompt");

        assertThat(result.text()).isEqualTo("- Blood pressure is 120/80 mmHg [Observation/1].");
        assertThat(result.promptEvalCount()).isEqualTo(1842);
        assertThat(result.evalCount()).isEqualTo(215);
        assertThat(result.durationMs()).isEqualTo(12_345L);
        assertThat(result.numCtx()).isEqualTo(8192);
    }
}
