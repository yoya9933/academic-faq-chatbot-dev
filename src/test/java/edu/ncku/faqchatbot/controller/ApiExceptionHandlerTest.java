package edu.ncku.faqchatbot.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void validationErrorReturnsSafe400Message() {
        ResponseEntity<java.util.Map<String, String>> response = handler.handleValidation(null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("error")).isEqualTo("輸入內容不合法，請確認問題內容與長度。");
    }

    @Test
    void malformedRequestErrorDoesNotLeakInternalDetails() {
        ResponseEntity<java.util.Map<String, String>> response =
                handler.handleBadRequest(new IllegalArgumentException("secret internal path /srv/app"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("error")).doesNotContain("secret").doesNotContain("/srv/app");
    }

    @Test
    void serviceErrorAndUnexpectedErrorHideInternalDetails() {
        ResponseEntity<java.util.Map<String, String>> unavailable =
                handler.handleIllegalState(new IllegalStateException("http://internal:11434 stacktrace"));
        ResponseEntity<java.util.Map<String, String>> generic =
                handler.handleGeneric(new RuntimeException("password=abc123"));

        assertThat(unavailable.getStatusCode().value()).isEqualTo(503);
        assertThat(unavailable.getBody().get("error")).doesNotContain("11434").doesNotContain("stacktrace");
        assertThat(generic.getStatusCode().value()).isEqualTo(500);
        assertThat(generic.getBody().get("error")).doesNotContain("password").doesNotContain("abc123");
    }
}
