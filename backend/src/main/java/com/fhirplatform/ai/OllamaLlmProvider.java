package com.fhirplatform.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Service
@ConditionalOnProperty(name = "ai.provider", havingValue = "ollama", matchIfMissing = true)
public class OllamaLlmProvider implements LlmProvider {

    public static final int DEFAULT_NUM_PREDICT = 700;

    private static final Logger log = LoggerFactory.getLogger(OllamaLlmProvider.class);

    private final RestTemplate restTemplate;
    private final String baseUrl;
    private final String model;
    private final double temperature;
    private final int numCtx;
    private final int numPredict;

    @Autowired
    public OllamaLlmProvider(
            RestTemplate restTemplate,
            @Value("${ollama.base-url:http://localhost:11434}") String baseUrl,
            @Value("${ollama.model:llama3.1:8b}") String model,
            @Value("${ollama.temperature:0.1}") double temperature,
            @Value("${ollama.num-ctx:8192}") int numCtx,
            @Value("${ollama.num-predict:700}") int numPredict) {
        this.restTemplate = restTemplate;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.temperature = temperature;
        this.numCtx = numCtx;
        this.numPredict = numPredict;
    }

    public OllamaLlmProvider(
            RestTemplate restTemplate,
            String baseUrl,
            String model,
            double temperature,
            int numCtx) {
        this(restTemplate, baseUrl, model, temperature, numCtx, DEFAULT_NUM_PREDICT);
    }

    @Override
    public String generateText(String prompt) {
        return generate(prompt).text();
    }

    @Override
    public LlmGenerationResult generate(String prompt) {
        String endpoint = baseUrl + "/api/generate";

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "prompt", prompt,
                "stream", false,
                "options", Map.of(
                        "temperature", temperature,
                        "num_ctx", numCtx,
                        "num_predict", numPredict
                )
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(endpoint, entity, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map<?, ?> body = response.getBody();
                String text = (String) body.get("response");
                Integer promptEvalCount = toInteger(body.get("prompt_eval_count"));
                Integer evalCount = toInteger(body.get("eval_count"));
                Long totalDurationNs = toLong(body.get("total_duration"));
                Long durationMs = totalDurationNs != null ? totalDurationNs / 1_000_000L : null;

                if (promptEvalCount != null && promptEvalCount >= numCtx) {
                    log.warn("Ollama prompt may have been truncated: prompt_eval_count={} >= num_ctx={} (model={})",
                            promptEvalCount, numCtx, model);
                }

                return new LlmGenerationResult(text, promptEvalCount, evalCount, durationMs, numCtx);
            } else {
                log.error("Ollama responded with status: {}", response.getStatusCode());
                throw new LlmProviderException("Ollama provider failed with status: " + response.getStatusCode());
            }
        } catch (RestClientException e) {
            log.error("Failed to communicate with Ollama: {}", e.getMessage());
            throw new LlmProviderException("Failed to communicate with Ollama", e);
        }
    }

    @Override
    public boolean isAvailable() {
        try {
            ResponseEntity<String> response = restTemplate.getForEntity(baseUrl + "/", String.class);
            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception e) {
            return false;
        }
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number num) {
            return num.intValue();
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value instanceof Number num) {
            return num.longValue();
        }
        return null;
    }
}
