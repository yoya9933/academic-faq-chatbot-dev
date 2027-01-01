package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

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
}
