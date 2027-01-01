package edu.ncku.faqchatbot.model;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ChatRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void shouldAcceptBoundaryValidRequest() {
        Set<ConstraintViolation<ChatRequest>> violations =
                validator.validate(new ChatRequest("校".repeat(500), "彈性學制辦公室"));

        assertThat(violations).isEmpty();
    }

    @Test
    void shouldRejectBlankAndOversizedMessageAndSource() {
        assertThat(validator.validate(new ChatRequest("", "註冊組"))).isNotEmpty();
        assertThat(validator.validate(new ChatRequest("   ", "註冊組"))).isNotEmpty();
        assertThat(validator.validate(new ChatRequest("校".repeat(501), "註冊組"))).isNotEmpty();
        assertThat(validator.validate(new ChatRequest("休學如何申請？", null))).isNotEmpty();
        assertThat(validator.validate(new ChatRequest("休學如何申請？", "x".repeat(33)))).isNotEmpty();
    }
}
