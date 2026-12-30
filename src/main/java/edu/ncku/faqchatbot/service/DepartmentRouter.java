package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.model.RouteResponse.Candidate;
import edu.ncku.faqchatbot.model.RouteResponse.Decision;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DepartmentRouter {

    // Offices scoring above this share of the best score are too close to call.
    private static final double ASK_RATIO = 0.65d;
    private static final String POLICY_REVIEW_SOURCE = "彈性學制辦公室";

    private final FaqRepository faqRepository;
    private final BM25Service bm25Service;
    private final FaqRelevanceGate faqRelevanceGate;

    public DepartmentRouter(
            FaqRepository faqRepository,
            BM25Service bm25Service,
            FaqRelevanceGate faqRelevanceGate
    ) {
        this.faqRepository = faqRepository;
        this.bm25Service = bm25Service;
        this.faqRelevanceGate = faqRelevanceGate;
    }

    public RouteResponse route(String message) {
        // Held policy questions must reach the office whose /chat path applies the hold.
        if (ChatService.requiresPolicyReview(message, POLICY_REVIEW_SOURCE)) {
            return new RouteResponse(Decision.AUTO, List.of(new Candidate(POLICY_REVIEW_SOURCE, "")));
        }

        List<FaqEntry> faqs = faqRepository.findAll();
        // Matches are sorted by score, so the first one seen is each office's best.
        Map<String, RetrievedFaq> bestBySource = new LinkedHashMap<>();
        for (RetrievedFaq match : bm25Service.search(maskGenericTerms(message), faqs, faqs.size())) {
            bestBySource.putIfAbsent(match.faq().source(), match);
        }

        // Same gate as /chat: never suggest an office that would refuse the question.
        List<RetrievedFaq> ranked = bestBySource.values().stream()
                .filter(match -> faqRelevanceGate.hasEvidence(message, faqRepository.findBySource(match.faq().source())))
                .toList();
        if (ranked.isEmpty()) {
            return new RouteResponse(Decision.NONE, List.of());
        }

        double cutoff = ranked.getFirst().score() * ASK_RATIO;
        List<Candidate> candidates = ranked.stream()
                .filter(match -> match.score() > cutoff)
                .map(match -> new Candidate(match.faq().source(), match.faq().question()))
                .toList();
        return new RouteResponse(candidates.size() == 1 ? Decision.AUTO : Decision.ASK, candidates);
    }

    // Blanks out generic terms so only the topic words are compared.
    private static String maskGenericTerms(String text) {
        StringBuilder masked = new StringBuilder(text);
        for (int i = 0; i < text.length() - 1; i++) {
            if (FaqRelevanceGate.GENERIC_BIGRAMS.contains(text.substring(i, i + 2))) {
                masked.setCharAt(i, ' ');
                masked.setCharAt(i + 1, ' ');
            }
        }
        return masked.toString();
    }
}
