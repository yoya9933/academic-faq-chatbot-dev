package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.SourceReference;
import edu.ncku.faqchatbot.scenario.Scenario;
import edu.ncku.faqchatbot.scenario.Scenario.Fact;
import edu.ncku.faqchatbot.scenario.Scenario.Reminder;
import edu.ncku.faqchatbot.scenario.Scenario.Topic;
import edu.ncku.faqchatbot.scenario.Scenario.Wording;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads a question using the scenario's wording: which topic it names, or that it names none. */
@Component
public class QuestionRules {

    /** The office whose /chat path holds conflicting policy questions; see docs/faq-review.md. */
    static final String HELD_OFFICE = "彈性學制辦公室";

    private final Scenario scenario;
    private final Wording wording;
    private final Set<String> topicTerms;
    private final Pattern topicOrFormWord;
    private final Pattern looseFormChar;

    public QuestionRules(Scenario scenario, Wording wording) {
        this.scenario = scenario;
        this.wording = wording;
        this.topicTerms = scenario.topics().stream()
                .flatMap(topic -> topic.terms().stream())
                .collect(Collectors.toUnmodifiableSet());
        // Longest first, so 學生證 (topic) is recognised before 學生 (form word).
        this.topicOrFormWord = Pattern.compile(
                Stream.of(topicTerms, wording.formWords(), scenario.formWords())
                        .flatMap(words -> words.stream())
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .map(Pattern::quote)
                        .collect(Collectors.joining("|")));
        String content = "[\\p{L}\\p{N}&&[^" + wording.formChars() + "]]";
        this.looseFormChar = Pattern.compile("(?<!" + content + ")[" + wording.formChars() + "](?!" + content + ")");
    }

    /** Conflicting policy, waiting for a person to confirm. Never answered, whichever office is picked. */
    public boolean isHeldForReview(String question) {
        return scenario.hasOffice(HELD_OFFICE) && ChatService.requiresPolicyReview(question, HELD_OFFICE);
    }

    public String clarifyPrompt() {
        return scenario.clarifyPrompt();
    }

    public List<String> topicLabels() {
        return scenario.topics().stream().map(Topic::label).toList();
    }

    /** The topics one office handles; every topic when it handles none. */
    public List<String> topicLabels(String office) {
        List<String> labels = scenario.topics().stream().filter(topic -> topic.office().equals(office)).map(Topic::label).toList();
        return labels.isEmpty() ? topicLabels() : labels;
    }

    /** The office picked by hand; the page sends "註冊組：原本的問題" to ask whether a topic is still missing. */
    public Optional<String> pickedOffice(String question) {
        return scenario.offices().stream().map(Scenario.Office::id)
                .filter(office -> question.startsWith(office + "："))
                .findFirst();
    }

    /** An office with a single topic needs no asking back: the topic is already clear. */
    public boolean needsTopic(String question, String office) {
        return lacksTopic(question) && topicLabels(office).size() != 1;
    }

    /** The topic picked after being asked back; the page sends "轉系：原本的問題". */
    public Optional<Topic> pickedTopic(String question) {
        return scenario.topics().stream()
                .filter(topic -> question.startsWith(topic.label() + "："))
                .findFirst();
    }

    /** Only the records on the picked topic; all of them when no topic was picked or none match. */
    public List<FaqEntry> onPickedTopic(String question, List<FaqEntry> faqs) {
        List<String> terms = pickedTopic(question).map(Topic::terms).orElse(List.of());
        List<FaqEntry> onTopic = faqs.stream().filter(faq -> containsAny(faq.question(), terms)).toList();
        return onTopic.isEmpty() ? faqs : onTopic;
    }

    /** The office in charge, when the question names exactly one known topic. */
    public Optional<String> officeOfOnlyTopic(String question) {
        List<Topic> named = scenario.topics().stream().filter(topic -> containsAny(question, topic.terms())).toList();
        return named.size() == 1 ? Optional.of(named.getFirst().office()) : Optional.empty();
    }

    /** True when the question and at least one FAQ title name the same topic term. */
    public boolean sharesTopic(String question, List<FaqEntry> faqs) {
        return question != null && faqs != null && topicTerms.stream()
                .filter(question::contains)
                .anyMatch(term -> faqs.stream().anyMatch(faq -> faq.question().contains(term)));
    }

    /** True when the question contains a keyword from the record's own title, such as 僑生; 申請 or 文件 do not count. */
    public boolean namesTitleKeyword(String question, FaqEntry faq) {
        return question != null && faq.keywords().stream().anyMatch(keyword -> keyword.length() > 1
                && question.contains(keyword) && faq.question().contains(keyword) && !lacksTopic(keyword));
    }

    /** The question with "how / when / apply / deadline" wording blanked out: what it is about. */
    public String topicText(String question) {
        return topicOrFormWord.matcher(question).replaceAll(match ->
                topicTerms.contains(match.group()) ? match.group() : " ".repeat(match.group().length()));
    }

    /**
     * topicText without 了要, 後要 and the like, which two unrelated sentences share by chance.
     * A form character next to a content one stays: 繳 in 繳費.
     */
    public String contentText(String question) {
        return looseFormChar.matcher(topicText(question)).replaceAll(" ");
    }

    /** True when only form wording is left, so no office can be inferred: ask back instead of guessing. */
    public boolean lacksTopic(String question) {
        return topicText(question).chars()
                .filter(Character::isLetterOrDigit)
                .filter(ch -> wording.formChars().indexOf(ch) < 0)
                .count() < 2;
    }

    /** An out-of-scope word counts only if nothing else in the question is known: 宿舍門禁刷不過學生證, 社團想借教室. */
    public boolean isOutOfScope(String question, List<FaqEntry> faqs) {
        return containsAny(question, scenario.outOfScope()) && !containsAny(question, topicTerms)
                && faqs.stream().noneMatch(faq -> namesTitleKeyword(withoutOutOfScopeWords(question), faq));
    }

    private String withoutOutOfScopeWords(String question) {
        for (String word : scenario.outOfScope()) {
            question = question.replace(word, " ");
        }
        return question;
    }

    public boolean asksForDeadline(String question) {
        return containsAny(question, wording.deadlineWords());
    }

    /** What to say when the question asks for an amount, a number, a fee or a time and no record mentions one. */
    public Optional<String> missingFact(String question, List<SourceReference> sources) {
        return wording.facts().stream()
                .filter(fact -> containsAny(question, fact.ask()))
                .filter(fact -> sources.stream().noneMatch(source ->
                        Pattern.compile(fact.evidence()).matcher(source.question() + source.answer()).find()))
                .map(Fact::missingReply)
                .findFirst();
    }

    public List<String> reminders(String question) {
        return scenario.reminders().stream()
                .filter(reminder -> containsAny(question, reminder.words()))
                .map(Reminder::text)
                .toList();
    }

    private static boolean containsAny(String text, Iterable<String> words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
