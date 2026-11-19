package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HybridRetrievalServiceTest {

    @Mock BM25Service bm25Service;
    @Mock EmbeddingRetrievalService embeddingRetrievalService;

    private final FaqEntry faq = new FaqEntry(
            "Q1", "彈性學制辦公室", "升大四可以申請校學士嗎？",
            "不可以。", List.of("校學士", "申請", "大四"), List.of());

    @Test
    void fallsBackToBm25IfQueryEmbeddingFailsAfterStartup() {
        var keyword = new RetrievedFaq(faq, 14.0d);
        when(bm25Service.search("校學士", List.of(faq), 10))
                .thenReturn(List.of(keyword));
        when(embeddingRetrievalService.isAvailable()).thenReturn(true);
        when(embeddingRetrievalService.search("校學士", List.of(faq), 10))
                .thenThrow(new IllegalStateException("Ollama embedding unavailable"));

        var result = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq), 5);

        assertThat(result.method()).isEqualTo("BM25");
        assertThat(result.matches()).containsExactly(keyword);
    }

    @Test
    void fallsBackToBm25WhenEmbeddingHasNoSourceMatches() {
        var keyword = new RetrievedFaq(faq, 14.0d);
        when(bm25Service.search("校學士", List.of(faq), 10))
                .thenReturn(List.of(keyword));
        when(embeddingRetrievalService.isAvailable()).thenReturn(true);
        when(embeddingRetrievalService.search("校學士", List.of(faq), 10))
                .thenReturn(List.of());

        var result = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq), 5);

        assertThat(result.method()).isEqualTo("BM25");
        assertThat(result.matches()).containsExactly(keyword);
    }

    @Test
    void reportsHybridOnlyWhenEmbeddingsActuallyContribute() {
        var keyword = new RetrievedFaq(faq, 14.0d);
        var semantic = new RetrievedFaq(faq, 0.85d);
        when(bm25Service.search("校學士", List.of(faq), 10))
                .thenReturn(List.of(keyword));
        when(embeddingRetrievalService.isAvailable()).thenReturn(true);
        when(embeddingRetrievalService.search("校學士", List.of(faq), 10))
                .thenReturn(List.of(semantic));

        var result = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq), 5);

        assertThat(result.method()).isEqualTo("Hybrid");
        assertThat(result.matches()).hasSize(1);
        assertThat(result.matches().getFirst().faq().id()).isEqualTo("Q1");
    }
}
