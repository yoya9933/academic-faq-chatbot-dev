package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class HybridRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(HybridRetrievalService.class);

    public record SearchResult(List<RetrievedFaq> matches, String method) {
    }

    private final BM25Service bm25Service;
    private final EmbeddingRetrievalService embeddingRetrievalService;

    public HybridRetrievalService(
            BM25Service bm25Service,
            EmbeddingRetrievalService embeddingRetrievalService
    ) {
        this.bm25Service = bm25Service;
        this.embeddingRetrievalService = embeddingRetrievalService;
    }

    public List<RetrievedFaq> search(String query, List<FaqEntry> faqs, int limit) {
        return searchWithMethod(query, faqs, limit).matches();
    }

    // The method is returned per request: fallback must not be mislabeled "Hybrid".
    public SearchResult searchWithMethod(String query, List<FaqEntry> faqs, int limit) {
        if (query == null || query.isBlank() || faqs == null || faqs.isEmpty() || limit <= 0) {
            return new SearchResult(List.of(), "BM25");
        }

        int candidateLimit = Math.max(limit * 2, limit);
        List<RetrievedFaq> bm25Matches = bm25Service.search(query, faqs, candidateLimit);
        List<RetrievedFaq> bm25Fallback = bm25Matches.stream().limit(limit).toList();
        if (!embeddingRetrievalService.isAvailable()) {
            return new SearchResult(bm25Fallback, "BM25");
        }

        List<RetrievedFaq> embeddingMatches;
        try {
            embeddingMatches = embeddingRetrievalService.search(query, faqs, candidateLimit);
        } catch (RuntimeException exception) {
            log.warn("Embedding retrieval unavailable; falling back to BM25: {}", exception.getClass().getSimpleName());
            return new SearchResult(bm25Fallback, "BM25");
        }
        if (embeddingMatches == null || embeddingMatches.isEmpty()) {
            return new SearchResult(bm25Fallback, "BM25");
        }
        Map<String, ScoredFaq> combined = new HashMap<>();

        mergeScores(combined, bm25Matches, 0.45d);
        mergeScores(combined, embeddingMatches, 0.55d);

        List<RetrievedFaq> ranked = combined.values().stream()
                .sorted(Comparator.comparingDouble(ScoredFaq::score).reversed()
                        .thenComparing(scored -> scored.faq().id(), Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(limit)
                .map(ScoredFaq::toRetrievedFaq)
                .toList();
        return new SearchResult(ranked, "Hybrid");
    }

    public boolean isHybridAvailable() {
        return embeddingRetrievalService.isAvailable();
    }

    private void mergeScores(Map<String, ScoredFaq> combined, List<RetrievedFaq> matches, double weight) {
        if (matches.isEmpty()) {
            return;
        }

        double maxScore = matches.stream()
                .mapToDouble(RetrievedFaq::score)
                .max()
                .orElse(1.0d);

        for (RetrievedFaq match : matches) {
            double normalizedScore = maxScore > 0.0d ? match.score() / maxScore : 0.0d;
            combined.compute(match.faq().id(), (id, existing) -> {
                if (existing == null) {
                    return new ScoredFaq(match.faq(), normalizedScore * weight);
                }
                return existing.add(normalizedScore * weight);
            });
        }
    }

    private record ScoredFaq(FaqEntry faq, double score) {
        private ScoredFaq add(double delta) {
            return new ScoredFaq(faq, score + delta);
        }

        private RetrievedFaq toRetrievedFaq() {
            return new RetrievedFaq(faq, score);
        }
    }
}
