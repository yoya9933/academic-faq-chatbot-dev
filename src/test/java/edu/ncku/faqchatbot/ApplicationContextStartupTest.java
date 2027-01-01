package edu.ncku.faqchatbot;

import edu.ncku.faqchatbot.service.EmbeddingRetrievalService;
import edu.ncku.faqchatbot.service.FaqRepository;
import edu.ncku.faqchatbot.service.OllamaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ApplicationContextStartupTest {

    @Autowired
    private EmbeddingRetrievalService embeddingRetrievalService;

    @MockBean
    private FaqRepository faqRepository;

    @MockBean
    private OllamaService ollamaService;

    @Test
    void contextLoadsWithExplicitEmbeddingServiceInjection() {
        assertThat(embeddingRetrievalService).isNotNull();
    }
}
