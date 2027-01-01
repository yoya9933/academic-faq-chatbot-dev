package edu.ncku.faqchatbot.service;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.output.Response;
import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmbeddingRetrievalServiceTest {

    private final FaqRepository faqRepository = mock(FaqRepository.class);
    private final EmbeddingRetrievalService service =
            new EmbeddingRetrievalService(faqRepository, "http://localhost:1", "test-model");

    private final FaqEntry faq = new FaqEntry(
            "Q1", "彈性學制辦公室", "校學士如何申請？",
            "檢附學習計畫書。", List.of("校學士", "申請"), List.of());

    @Test
    void shouldBeUnavailableBeforeIndexing() {
        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void shouldReturnEmptyForBlankQueryOrInvalidLimitWithoutCallingModel() {
        assertThat(service.search(null, List.of(faq), 5)).isEmpty();
        assertThat(service.search("  ", List.of(faq), 5)).isEmpty();
        assertThat(service.search("校學士", List.of(), 5)).isEmpty();
        assertThat(service.search("校學士", null, 5)).isEmpty();
        assertThat(service.search("校學士", List.of(faq), 0)).isEmpty();
    }

    @Test
    void shouldReturnEmptyWhenStoreHasNotBeenBuilt() {
        assertThat(service.search("校學士", List.of(faq), 5)).isEmpty();
    }

    @Test
    void shouldRetryIndexingAfterCooldownAndBecomeAvailable() {
        OllamaEmbeddingModel model = mock(OllamaEmbeddingModel.class);
        when(faqRepository.findAll()).thenReturn(List.of(faq));
        when(model.embed(any(TextSegment.class)))
                .thenThrow(new IllegalStateException("embedding down"))
                .thenThrow(new IllegalStateException("embedding down"))
                .thenReturn(Response.from(Embedding.from(new float[]{1.0f, 0.0f})));
        EmbeddingRetrievalService retrying =
                new EmbeddingRetrievalService(faqRepository, model, 0L);

        assertThat(retrying.isAvailable()).isFalse();
        assertThat(retrying.isAvailable()).isTrue();
        verify(model, times(3)).embed(any(TextSegment.class));
    }

    @Test
    void shouldRespectRetryCooldownWhenEmbeddingFails() {
        OllamaEmbeddingModel model = mock(OllamaEmbeddingModel.class);
        when(faqRepository.findAll()).thenReturn(List.of(faq));
        when(model.embed(any(TextSegment.class))).thenThrow(new IllegalStateException("embedding down"));
        EmbeddingRetrievalService retrying =
                new EmbeddingRetrievalService(faqRepository, model, 60_000L);

        assertThat(retrying.isAvailable()).isFalse();
        assertThat(retrying.isAvailable()).isFalse();
        verify(model, times(2)).embed(any(TextSegment.class));
    }
}
