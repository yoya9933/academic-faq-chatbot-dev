package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import edu.ncku.faqchatbot.model.OllamaGenerateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

/**
 * The original request plus "think": false. Models such as Qwen3.5 otherwise spend the whole
 * answer length on English reasoning. Ollama accepts the field for models that cannot think.
 * A silent or unreachable model is not an error here: the official records are already at hand.
 */
@Service
@Primary
public class ScenarioOllamaService extends OllamaService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioOllamaService.class);
    /** The records were found, so the caller can still show them. Contains 不確定, which query rewriting skips. */
    static final String NO_MODEL_ANSWER = "（模型沒有回答，不確定）";
    private static final String MODEL_REFUSAL = "不確定，請聯絡系辦";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Request(String model, String prompt, boolean stream, boolean think,
                           @JsonProperty("keep_alive") String keepAlive, Map<String, Object> options) {
    }

    private final RestTemplate restTemplate;
    private final int answerMaxTokens;
    private final String keepAlive;
    private final int contextLength;
    private final int batchSize;

    public ScenarioOllamaService(
            RestTemplate restTemplate,
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.model}") String model,
            @Value("${ollama.answer-max-tokens:96}") int answerMaxTokens,
            @Value("${ollama.keep-alive:}") String keepAlive,
            @Value("${ollama.context-length:0}") int contextLength,
            @Value("${ollama.batch-size:0}") int batchSize
    ) {
        super(restTemplate, baseUrl, model, answerMaxTokens, keepAlive, contextLength, batchSize);
        this.restTemplate = restTemplate;
        this.answerMaxTokens = answerMaxTokens;
        this.keepAlive = keepAlive == null || keepAlive.isBlank() ? null : keepAlive;
        this.contextLength = contextLength;
        this.batchSize = batchSize;
    }

    @Override
    public String generate(String prompt) {
        if (prompt.startsWith(ScenarioPromptService.OFFICIAL_TEXT)) {
            return prompt.substring(ScenarioPromptService.OFFICIAL_TEXT.length());
        }
        try {
            String reply = request(prompt, answerMaxTokens);
            return reply.isBlank() || reply.equals(MODEL_REFUSAL) ? NO_MODEL_ANSWER : reply;
        } catch (IllegalStateException exception) {
            log.warn("Answering without the model: {}", exception.getMessage());
            return NO_MODEL_ANSWER;
        }
    }

    @Override
    public boolean warmUp() {
        try {
            boolean ready = !request("Reply with OK.", 8).isBlank();
            log.info("Ollama warm-up for model '{}': {}", getModel(), ready ? "ready" : "empty response");
            return ready;
        } catch (IllegalStateException exception) {
            log.warn("Ollama warm-up failed: {}", exception.getMessage());
            return false;
        }
    }

    private String request(String prompt, int maxTokens) {
        Map<String, Object> options = new HashMap<>(Map.of("temperature", 0, "num_predict", maxTokens));
        if (contextLength > 0) {
            options.put("num_ctx", contextLength);
        }
        if (batchSize > 0) {
            options.put("num_batch", batchSize);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            OllamaGenerateResponse response = restTemplate.postForObject(getBaseUrl() + "/api/generate",
                    new HttpEntity<>(new Request(getModel(), prompt, false, false, keepAlive, options), headers),
                    OllamaGenerateResponse.class);
            return response == null || response.response() == null ? "" : response.response().trim();
        } catch (RestClientException exception) {
            // The message carries Ollama's own reason, such as "model 'x' not found".
            throw new IllegalStateException("Ollama request to %s failed: %s"
                    .formatted(getBaseUrl(), exception.getMessage()), exception);
        }
    }
}
