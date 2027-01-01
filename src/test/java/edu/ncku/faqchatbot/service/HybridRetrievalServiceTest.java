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

    @Test
    void returnsEmptyWithoutCallingEmbeddingsForInvalidInput() {
        var service = new HybridRetrievalService(bm25Service, embeddingRetrievalService);

        assertThat(service.searchWithMethod(null, List.of(faq), 5).matches()).isEmpty();
        assertThat(service.searchWithMethod("  ", List.of(faq), 5).matches()).isEmpty();
        assertThat(service.searchWithMethod("校學士", List.of(), 5).matches()).isEmpty();
        assertThat(service.searchWithMethod("校學士", null, 5).matches()).isEmpty();
        assertThat(service.searchWithMethod("校學士", List.of(faq), 0).matches()).isEmpty();
    }

    @Test
    void ranksByWeightedNormalizedScoreAndLimitsResults() {
        FaqEntry other = new FaqEntry(
                "Q2", "彈性學制辦公室", "成績單如何申請？",
                "線上申請。", List.of("成績單", "申請"), List.of());
        var bm25Top = new RetrievedFaq(faq, 10.0d);
        var semanticTop = new RetrievedFaq(other, 0.9d);
        when(bm25Service.search("校學士", List.of(faq, other), 4))
                .thenReturn(List.of(bm25Top));
        when(embeddingRetrievalService.isAvailable()).thenReturn(true);
        when(embeddingRetrievalService.search("校學士", List.of(faq, other), 4))
                .thenReturn(List.of(semanticTop));
        when(bm25Service.search("校學士", List.of(faq, other), 2))
                .thenReturn(List.of(bm25Top));
        when(embeddingRetrievalService.search("校學士", List.of(faq, other), 2))
                .thenReturn(List.of(semanticTop));

        var result = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq, other), 2);

        assertThat(result.method()).isEqualTo("Hybrid");
        assertThat(result.matches()).extracting(match -> match.faq().id()).containsExactly("Q2", "Q1");
        assertThat(result.matches().getFirst().score()).isEqualTo(0.55d);
        assertThat(result.matches().get(1).score()).isEqualTo(0.45d);

        var limited = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq, other), 1);
        assertThat(limited.matches()).hasSize(1);
        assertThat(limited.matches().getFirst().faq().id()).isEqualTo("Q2");
    }

    @Test
    void addsBm25AndEmbeddingContributionsForSameFaq() {
        var keyword = new RetrievedFaq(faq, 14.0d);
        var semantic = new RetrievedFaq(faq, 0.85d);
        when(bm25Service.search("校學士", List.of(faq), 10)).thenReturn(List.of(keyword));
        when(embeddingRetrievalService.isAvailable()).thenReturn(true);
        when(embeddingRetrievalService.search("校學士", List.of(faq), 10)).thenReturn(List.of(semantic));

        var result = new HybridRetrievalService(bm25Service, embeddingRetrievalService)
                .searchWithMethod("校學士", List.of(faq), 5);

        assertThat(result.matches()).hasSize(1);
        assertThat(result.matches().getFirst().score()).isEqualTo(1.0d);
    }
}
