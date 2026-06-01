package edu.ncku.faqchatbot.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OllamaGenerateRequest(
        String model,
        String prompt,
        boolean stream,
        @JsonProperty("keep_alive")
        String keepAlive,
        Map<String, Object> options
) {
}
