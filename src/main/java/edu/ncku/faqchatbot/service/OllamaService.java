package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.OllamaGenerateRequest;
import edu.ncku.faqchatbot.model.OllamaGenerateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

@Service
public class OllamaService {

    private static final Logger log = LoggerFactory.getLogger(OllamaService.class);

    private final RestTemplate restTemplate;
    private final String ollamaTagsUrl;
    private final String ollamaGenerateUrl;
    private final String baseUrl;
    private final String model;
    private final int answerMaxTokens;
    private final String keepAlive;
    private final Integer contextLength;
    private final Integer batchSize;

    public OllamaService(
            RestTemplate restTemplate,
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.model}") String model,
            @Value("${ollama.answer-max-tokens:96}") int answerMaxTokens,
            @Value("${ollama.keep-alive:}") String keepAlive,
            @Value("${ollama.context-length:0}") int contextLength,
            @Value("${ollama.batch-size:0}") int batchSize
    ) {
        this.restTemplate = restTemplate;
        this.baseUrl = baseUrl;
        this.ollamaTagsUrl = baseUrl + "/api/tags";
        this.ollamaGenerateUrl = baseUrl + "/api/generate";
        this.model = model;
        this.answerMaxTokens = answerMaxTokens;
        this.keepAlive = keepAlive == null || keepAlive.isBlank() ? null : keepAlive;
        this.contextLength = contextLength > 0 ? contextLength : null;
        this.batchSize = batchSize > 0 ? batchSize : null;
    }

    public String generate(String prompt) {
        Map<String, Object> options = defaultOptions();
        options.put("num_predict", answerMaxTokens);

        OllamaGenerateResponse response = postGenerate(prompt, options);

        if (response == null || response.response() == null || response.response().isBlank()) {
            return "不確定，請聯絡系辦";
        }

        return response.response().trim();
    }

    public boolean isReachable() {
        try {
            restTemplate.getForObject(ollamaTagsUrl, String.class);
            return true;
        } catch (RestClientException exception) {
            log.warn("Ollama health check failed: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    public boolean warmUp() {
        try {
            Map<String, Object> options = defaultOptions();
            options.put("num_predict", 8);
            OllamaGenerateResponse response = postGenerate("Reply with OK.", options);
            boolean ready = response != null && response.response() != null && !response.response().isBlank();
            if (ready) {
                log.info("Ollama warm-up completed for model '{}'.", model);
            } else {
                log.warn("Ollama warm-up finished with an empty response for model '{}'.", model);
            }
            return ready;
        } catch (IllegalStateException exception) {
            log.warn("Ollama warm-up failed: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getModel() {
        return model;
    }

    private OllamaGenerateResponse postGenerate(String prompt, Map<String, Object> options) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalStateException("Ollama prompt must not be blank.");
        }
        OllamaGenerateRequest request = new OllamaGenerateRequest(model, prompt, false, keepAlive, options);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<OllamaGenerateRequest> entity = new HttpEntity<>(request, headers);

        try {
            return restTemplate.postForObject(
                    ollamaGenerateUrl,
                    entity,
                    OllamaGenerateResponse.class
            );
        } catch (HttpStatusCodeException exception) {
            throw new IllegalStateException(buildOllamaErrorMessage(exception), exception);
        } catch (RestClientException exception) {
            throw new IllegalStateException(
                    "Ollama request to %s failed: %s".formatted(baseUrl, exception.getMessage()),
                    exception
            );
        }
    }

    private Map<String, Object> defaultOptions() {
        Map<String, Object> options = new HashMap<>();
        options.put("temperature", 0);
        if (contextLength != null) {
            options.put("num_ctx", contextLength);
        }
        if (batchSize != null) {
            options.put("num_batch", batchSize);
        }
        return options;
    }

    private String buildOllamaErrorMessage(HttpStatusCodeException exception) {
        String responseBody = exception.getResponseBodyAsString();
        if (exception.getStatusCode().value() == 404 && responseBody != null && responseBody.contains("not found")) {
            return "Ollama model '%s' is not available. Set OLLAMA_MODEL to an installed model or run 'ollama pull %s'."
                    .formatted(model, model);
        }

        return "Ollama request failed with status %s.".formatted(exception.getStatusCode().value());
    }
}
