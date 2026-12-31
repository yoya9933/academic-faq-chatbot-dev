package edu.ncku.faqchatbot.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/**
 * Everything that differs between one competition entry and another, read from
 * scenarios/{id}/scenario.json. Switch with CHATBOT_SCENARIO; no Java change needed.
 */
public record Scenario(
        String id,
        List<String> faqFiles,
        List<String> anonymizeFiles,  // keep the campus one: index.html itself carries the school name
        List<Office> offices,
        Page page,              // null: keep index.html as it is
        String assistantRole,   // null: keep the original prompt wording
        String uncertainReply,  // null: keep the original refusal wording
        String clarifyPrompt,
        List<Topic> topics,
        List<String> formWords,
        List<String> outOfScope,
        List<List<String>> synonyms,     // words students use and words the records use, treated as the same
        Map<String, String> validUntil,  // FAQ id → last day (yyyy-MM-dd) the record holds
        List<Reminder> reminders
) {

    public Scenario {
        synonyms = synonyms == null ? List.of() : synonyms;
        validUntil = validUntil == null ? Map.of() : validUntil;
        reminders = reminders == null ? List.of() : reminders;
    }

    /** id must equal "source" in the FAQ files. */
    public record Office(String id, String label, String placeholder, String contact) {
    }

    /** One thing people come to do. terms are the words that identify it in a question. */
    public record Topic(String label, String office, List<String> terms) {
    }

    public record Page(String title, String badge, String heading, String lead, String notice) {
    }

    /** Added below the answer whenever the question contains one of the words. */
    public record Reminder(List<String> words, String text) {
    }

    /** Something a question can ask for, and the pattern that proves a record talks about it. */
    public record Fact(List<String> ask, String evidence, String missingReply) {
    }

    /** Question wording shared by every scenario, from scenarios/wording.json. */
    public record Wording(List<String> formWords, String formChars, List<String> deadlineWords, List<Fact> facts) {
    }

    public static Scenario load(ObjectMapper objectMapper, String id) {
        Scenario scenario = read(objectMapper, "scenarios/" + id + "/scenario.json", Scenario.class);
        for (Topic topic : scenario.topics()) {
            if (!scenario.hasOffice(topic.office())) {
                throw new IllegalStateException("場景 %s 的業務「%s」指到不存在的單位「%s」"
                        .formatted(id, topic.label(), topic.office()));
            }
        }
        return scenario;
    }

    public static <T> T read(ObjectMapper objectMapper, String path, Class<T> type) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("找不到場景檔案：" + path);
        }
        try (InputStream input = resource.getInputStream()) {
            return objectMapper.readValue(input, type);
        } catch (IOException exception) {
            throw new UncheckedIOException("場景檔案格式錯誤：" + path, exception);
        }
    }

    public boolean hasOffice(String officeId) {
        return offices.stream().anyMatch(office -> office.id().equals(officeId));
    }
}
