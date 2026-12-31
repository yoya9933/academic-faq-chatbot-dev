package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.model.RouteResponse.Candidate;
import edu.ncku.faqchatbot.model.RouteResponse.Decision;
import edu.ncku.faqchatbot.scenario.Scenario.Topic;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

@Service
public class DepartmentRouter {

    // Offices scoring above this share of the best score are too close to call.
    private static final double ASK_RATIO = 0.65d;
    private static final int MAX_SUGGESTIONS = 3;

    private final FaqRepository faqRepository;
    private final BM25Service bm25Service;
    private final ScenarioRelevanceGate relevanceGate;
    private final QuestionRules questionRules;

    public DepartmentRouter(
            FaqRepository faqRepository,
            BM25Service bm25Service,
            ScenarioRelevanceGate relevanceGate,
            QuestionRules questionRules
    ) {
        this.faqRepository = faqRepository;
        this.bm25Service = bm25Service;
        this.relevanceGate = relevanceGate;
        this.questionRules = questionRules;
    }

    public RouteResponse route(String message) {
        Optional<String> pickedOffice = questionRules.pickedOffice(message);
        if (pickedOffice.isPresent()) {
            String office = pickedOffice.get();
            return questionRules.needsTopic(message.substring(office.length() + 1), office)
                    ? RouteResponse.clarify(questionRules.clarifyPrompt(), questionRules.topicLabels(office))
                    : new RouteResponse(Decision.AUTO, List.of(new Candidate(office, "")));
        }
        // Held policy questions must reach the office whose /chat path applies the hold.
        if (questionRules.isHeldForReview(message)) {
            return new RouteResponse(Decision.AUTO, List.of(new Candidate(QuestionRules.HELD_OFFICE, "")));
        }

        Optional<Topic> pickedTopic = questionRules.pickedTopic(message);
        if (pickedTopic.isPresent()) {
            return new RouteResponse(Decision.AUTO, List.of(new Candidate(pickedTopic.get().office(), "")));
        }
        List<FaqEntry> faqs = faqRepository.findAll();
        if (questionRules.isOutOfScope(message, faqs)) {
            return new RouteResponse(Decision.NONE, List.of());
        }
        // "申請截止日期是什麼時候？" fits every office: ask which topic before choosing one.
        if (questionRules.lacksTopic(message)) {
            return RouteResponse.clarify(questionRules.clarifyPrompt(), questionRules.topicLabels());
        }

        // Matches are sorted by score, so the first one seen is each office's best.
        Map<String, RetrievedFaq> bestBySource = new LinkedHashMap<>();
        List<RetrievedFaq> matches = bm25Service.search(questionRules.topicText(message), faqs, faqs.size());
        for (RetrievedFaq match : matches) {
            bestBySource.putIfAbsent(match.faq().source(), match);
        }

        // Enough evidence to answer, judged like /chat: never choose an office that would refuse the question.
        List<RetrievedFaq> ranked = bestBySource.values().stream()
                .filter(match -> relevanceGate.sharesWording(message, faqRepository.findBySource(match.faq().source())))
                .toList();
        if (ranked.isEmpty()) {
            return suggest(message, Stream.concat(matches.stream().map(RetrievedFaq::faq), faqs.stream()).distinct().toList());
        }

        double cutoff = ranked.getFirst().score() * ASK_RATIO;
        // If the best match is not the office in charge of the topic, let the student choose.
        String officeInCharge = questionRules.officeOfOnlyTopic(message).orElse("");
        List<Candidate> candidates = ranked.stream()
                .filter(match -> match.score() > cutoff || match.faq().source().equals(officeInCharge))
                .map(match -> new Candidate(match.faq().source(), match.faq().question()))
                .toList();
        return new RouteResponse(candidates.size() == 1 ? Decision.AUTO : Decision.ASK, candidates);
    }

    /** No shared wording: offer the closest records to choose from, but never choose for the student. */
    private RouteResponse suggest(String message, List<FaqEntry> faqs) {
        Map<String, Candidate> closest = new LinkedHashMap<>();
        relevanceGate.suggestions(message, faqs)
                .forEach(faq -> closest.putIfAbsent(faq.source(), new Candidate(faq.source(), faq.question())));
        return new RouteResponse(closest.isEmpty() ? Decision.NONE : Decision.ASK,
                closest.values().stream().limit(MAX_SUGGESTIONS).toList());
    }
}
