package edu.ncku.faqchatbot.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RouteRequest(
        @NotBlank(message = "message is required") @Size(max = 500) String message
) {
}
