package edu.ncku.faqchatbot.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank(message = "message is required") @Size(max = 500) String message,
        @NotBlank(message = "source is required") @Size(max = 32) String source
) {
}
