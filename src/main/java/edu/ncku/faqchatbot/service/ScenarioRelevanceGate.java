package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Two levels of evidence. Shared content words are enough to answer. A single title keyword, a chance match of
 * function words (all the original gate asks for) or a close meaning only suggests a record: it may be shown as
 * "the closest one", but never presented as the answer.
 */
@Component
@Primary
public class ScenarioRelevanceGate extends FaqRelevanceGate {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRelevanceGate.class);
    // Measured with bge-m3; another embedding model needs its own value.
    private static final double CLOSE_MEANING = 0.62d;

    private final QuestionRules questionRules;
    private final EmbeddingRetrievalService embeddingRetrievalService;

    public ScenarioRelevanceGate(QuestionRules questionRules, EmbeddingRetrievalService embeddingRetrievalService) {
        this.questionRules = questionRules;
        this.embeddingRetrievalService = embeddingRetrievalService;
    }

    @Override
    public boolean hasEvidence(String question, List<FaqEntry> faqs) {
        return sharesWording(question, faqs) || !suggestions(question, faqs).isEmpty();
    }

    /** Enough to answer. */
    public boolean sharesWording(String question, List<FaqEntry> faqs) {
        return question != null && super.hasEvidence(questionRules.contentText(question), faqs)
                || questionRules.sharesTopic(question, faqs);
    }

    /** Records worth showing without enough evidence to answer: closest meaning first, then in the given order. */
    public List<FaqEntry> suggestions(String question, List<FaqEntry> faqs) {
        if (question == null || question.isBlank() || faqs == null) {
            return List.of();
        }
        return Stream.concat(closeInMeaning(question, faqs).stream(),
                faqs.stream().filter(faq -> questionRules.namesTitleKeyword(question, faq)
                        || super.hasEvidence(question, List.of(faq)))).distinct().toList();
    }

    private List<FaqEntry> closeInMeaning(String question, List<FaqEntry> faqs) {
        if (!embeddingRetrievalService.isAvailable()) {
            return List.of();
        }
        try {
            // Scores come back as (cosine + 1) / 2.
            return embeddingRetrievalService.search(question, faqs, ScenarioRetrieval.EVERY_RECORD).stream()
                    .filter(match -> match.score() * 2 - 1 >= CLOSE_MEANING)
                    .sorted(Comparator.comparingDouble(RetrievedFaq::score).reversed())
                    .map(RetrievedFaq::faq).toList();
        } catch (RuntimeException exception) {
            log.warn("Embedding unavailable; checking wording only: {}", exception.toString());
            return List.of();
        }
    }
}
