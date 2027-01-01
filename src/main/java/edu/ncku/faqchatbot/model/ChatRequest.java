package edu.ncku.faqchatbot.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ChatRequest(
        @NotBlank(message = "message is required") @Size(max = 500) String message,
        @NotBlank(message = "source is required") @Size(max = 32) String source,
        List<String> history
) {
    public ChatRequest {
        history = history == null ? List.of() : history;
    }

    public ChatRequest(String message, String source) {
        this(message, source, List.of());
    }
}
