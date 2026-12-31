package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Ranks by keyword and meaning together. The original divides each cosine by the best one, which leaves
 * every record near 1 and lets BM25 decide alone; here the office's closest record is 1 and its farthest 0.
 */
@Service
@Primary
public class ScenarioRetrieval extends HybridRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRetrieval.class);

    // Measured on 240 labelled questions; nearby values gave about the same result.
    private static final double KEYWORD_WEIGHT = 0.35d;
    private static final double CLEAR_LEAD = 0.3d;
    private static final int CLOSE_CALL_RECORDS = 3;
    // ChatService drops everything but the first record from 0.98 up.
    private static final double BELOW_SINGLE_RECORD_CUTOFF = 0.97d;
    // The store searches all offices together before filtering, so a small limit would miss records.
    static final int EVERY_RECORD = 10_000;

    private final BM25Service bm25Service;
    private final EmbeddingRetrievalService embeddingRetrievalService;
    private final QuestionRules questionRules;

    public ScenarioRetrieval(
            BM25Service bm25Service,
            EmbeddingRetrievalService embeddingRetrievalService,
            QuestionRules questionRules
    ) {
        super(bm25Service, embeddingRetrievalService);
        this.bm25Service = bm25Service;
        this.embeddingRetrievalService = embeddingRetrievalService;
        this.questionRules = questionRules;
    }

    @Override
    public SearchResult searchWithMethod(String query, List<FaqEntry> faqs, int limit) {
        // Without this, "轉系：申請截止日期…" matches a refund record that repeats "申請截止日期".
        List<FaqEntry> candidates = questionRules.onPickedTopic(query, faqs);
        List<RetrievedFaq> keyword = bm25Service.search(query, candidates, limit * 2);
        // Closeness spans the whole office: a topic may hold two records, and one of two is always "farthest".
        Map<String, Double> closeness = closeness(query, faqs);
        if (closeness.isEmpty()) {
            return new SearchResult(keyword.stream().limit(limit).toList(), "BM25");
        }

        Map<String, Double> keywordScores = keyword.stream()
                .collect(Collectors.toMap(match -> match.faq().id(), match -> match.score() / keyword.getFirst().score()));
        List<RetrievedFaq> ranked = candidates.stream()
                .map(faq -> new RetrievedFaq(faq, KEYWORD_WEIGHT * keywordScores.getOrDefault(faq.id(), 0.0d)
                        + (1 - KEYWORD_WEIGHT) * closeness.getOrDefault(faq.id(), keywordScores.getOrDefault(faq.id(), 0.0d))))
                .sorted(Comparator.comparingDouble(RetrievedFaq::score).reversed())
                .toList();
        if (standsOut(ranked, keyword, faqs.size())) {
            return new SearchResult(ranked.subList(0, 1), "Hybrid");
        }
        return new SearchResult(ranked.stream()
                .limit(Math.min(limit, CLOSE_CALL_RECORDS))
                .map(match -> new RetrievedFaq(match.faq(), Math.min(match.score(), BELOW_SINGLE_RECORD_CUTOFF)))
                .toList(), "Hybrid");
    }

    /** A single record is shown as the answer, so keyword and meaning must both put it first, by a clear margin. */
    private static boolean standsOut(List<RetrievedFaq> ranked, List<RetrievedFaq> keyword, int officeSize) {
        // In a tiny office the 0-to-1 scale exaggerates every lead, and giving all of its records costs nothing.
        return officeSize > CLOSE_CALL_RECORDS && ranked.size() > 1 && !keyword.isEmpty()
                && ranked.get(0).faq().equals(keyword.getFirst().faq())
                && ranked.get(0).score() - ranked.get(1).score() >= CLEAR_LEAD;
    }

    /** 1 for the record closest in meaning, 0 for the farthest; empty when embeddings are unavailable. */
    private Map<String, Double> closeness(String query, List<FaqEntry> faqs) {
        if (!embeddingRetrievalService.isAvailable()) {
            return Map.of();
        }
        List<RetrievedFaq> matches;
        try {
            matches = embeddingRetrievalService.search(query, faqs, EVERY_RECORD);
        } catch (RuntimeException exception) {
            log.warn("Embedding retrieval unavailable; falling back to BM25: {}", exception.toString());
            return Map.of();
        }
        if (matches.isEmpty()) {
            return Map.of();
        }
        DoubleSummaryStatistics scores = matches.stream().mapToDouble(RetrievedFaq::score).summaryStatistics();
        double range = scores.getMax() - scores.getMin();
        return matches.stream().collect(Collectors.toMap(match -> match.faq().id(),
                match -> range > 0 ? (match.score() - scores.getMin()) / range : 1.0d));
    }
}
