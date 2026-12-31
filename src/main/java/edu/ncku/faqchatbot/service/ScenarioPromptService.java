package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.SourceReference;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Decides whether a model is needed at all. One record that clearly fits is the answer; records without enough
 * evidence are shown as they are. Only close calls go to the model, with the original rules and the scenario's role.
 */
@Service
@Primary
public class ScenarioPromptService extends PromptService {

    static final String ORIGINAL_ROLE = "an academic assistant helping students with university policy questions";
    /** Marks a "prompt" that already is the answer; ScenarioOllamaService returns the rest without calling the model. */
    static final String OFFICIAL_TEXT = "OFFICIAL TEXT:\n";
    static final String UNSURE = "不確定這是不是你要問的。";
    private static final int MAX_RECORDS = 3;

    private final Scenario scenario;
    private final ScenarioRelevanceGate relevanceGate;

    public ScenarioPromptService(Scenario scenario, ScenarioRelevanceGate relevanceGate) {
        this.scenario = scenario;
        this.relevanceGate = relevanceGate;
    }

    @Override
    public String buildPrompt(String userQuestion, List<RetrievedFaq> matches) {
        // Judged on the records about to be shown, not on the whole office.
        List<FaqEntry> records = matches.stream().map(RetrievedFaq::faq).toList();
        if (!relevanceGate.sharesWording(userQuestion, records)) {
            return OFFICIAL_TEXT + UNSURE + closestRecords(records.stream()
                    .map(faq -> new SourceReference(faq.id(), faq.question(), faq.answer(), 0, List.of())).toList());
        }
        if (records.size() == 1) {
            return OFFICIAL_TEXT + records.getFirst().answer();
        }
        String prompt = super.buildPrompt(userQuestion, matches);
        return scenario.assistantRole() == null ? prompt : prompt.replace(ORIGINAL_ROLE, scenario.assistantRole());
    }

    /** The official wording of the first records, each under its own title. */
    static String closestRecords(List<SourceReference> records) {
        return "以下是最接近的官方資料：" + records.stream()
                .limit(MAX_RECORDS)
                .map(record -> "\n\n【" + record.question() + "】\n" + record.answer())
                .collect(Collectors.joining());
    }
}
