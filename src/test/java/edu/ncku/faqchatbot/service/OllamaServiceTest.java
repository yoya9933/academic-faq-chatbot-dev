package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.OllamaGenerateResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OllamaServiceTest {

    @Mock
    private RestTemplate restTemplate;

    private OllamaService service() {
        return new OllamaService(restTemplate, "http://localhost:11434", "llama3.2", 96, "", 0, 0);
    }

    @Test
    void shouldRejectBlankPromptWithoutCallingOllama() {
        OllamaService service = service();

        assertThatThrownBy(() -> service.generate(" "))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(restTemplate);
    }

    @Test
    void shouldReturnRefusalWhenOllamaResponseIsEmpty() {
        when(restTemplate.postForObject(anyString(), any(), eq(OllamaGenerateResponse.class)))
                .thenReturn(new OllamaGenerateResponse("   "));

        assertThat(service().generate("prompt")).isEqualTo("不確定，請聯絡系辦");
    }

    @Test
    void shouldWrapTransportFailureAndReportUnreachable() {
        when(restTemplate.postForObject(anyString(), any(), eq(OllamaGenerateResponse.class)))
                .thenThrow(new ResourceAccessException("Connection refused"));
        when(restTemplate.getForObject(anyString(), eq(String.class)))
                .thenThrow(new ResourceAccessException("Connection refused"));

        assertThatThrownBy(() -> service().generate("prompt"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failed");
        assertThat(service().isReachable()).isFalse();
    }
}
