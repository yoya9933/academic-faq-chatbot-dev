package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class HybridRetrievalService {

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
        List<RetrievedFaq> bm25Matches = bm25Service.search(query, faqs, Math.max(limit * 2, limit));
        if (!embeddingRetrievalService.isAvailable()) {
            return bm25Matches.stream()
                    .limit(limit)
                    .toList();
        }

        List<RetrievedFaq> embeddingMatches = embeddingRetrievalService.search(query, faqs, Math.max(limit * 2, limit));
        Map<String, ScoredFaq> combined = new HashMap<>();

        mergeScores(combined, bm25Matches, 0.45d);
        mergeScores(combined, embeddingMatches, 0.55d);

        return combined.values().stream()
                .sorted(Comparator.comparingDouble(ScoredFaq::score).reversed())
                .limit(limit)
                .map(ScoredFaq::toRetrievedFaq)
                .toList();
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
