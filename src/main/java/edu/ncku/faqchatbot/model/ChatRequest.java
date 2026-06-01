package edu.ncku.faqchatbot.model;

import jakarta.validation.constraints.NotBlank;

public record ChatRequest(
        @NotBlank(message = "message is required") String message,
        @NotBlank(message = "source is required") String source
) {
}
