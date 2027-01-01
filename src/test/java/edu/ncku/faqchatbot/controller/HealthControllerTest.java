package edu.ncku.faqchatbot.controller;

import edu.ncku.faqchatbot.service.OllamaService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HealthControllerTest {

    private final OllamaService ollamaService = mock(OllamaService.class);
    private final HealthController controller = new HealthController(ollamaService);

    @Test
    void reportsReachableWithoutLeakingBaseUrl() {
        when(ollamaService.isReachable()).thenReturn(true);
        when(ollamaService.getModel()).thenReturn("llama3");
        when(ollamaService.getBaseUrl()).thenReturn("http://internal-ollama:11434");

        ResponseEntity<Map<String, Object>> response = controller.ollama();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).containsEntry("reachable", true);
        assertThat(response.getBody()).containsEntry("model", "llama3");
        assertThat(response.getBody()).doesNotContainKey("baseUrl");
        assertThat(response.getBody().values()).noneMatch(value -> String.valueOf(value).contains("11434"));
    }

    @Test
    void reportsServiceUnavailableWhenOllamaIsDown() {
        when(ollamaService.isReachable()).thenReturn(false);
        when(ollamaService.getModel()).thenReturn("llama3");

        ResponseEntity<Map<String, Object>> response = controller.ollama();

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).containsEntry("reachable", false);
        assertThat(response.getBody()).doesNotContainKey("baseUrl");
    }
}
