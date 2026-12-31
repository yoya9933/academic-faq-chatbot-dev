package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.SourceReference;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wraps the original /chat flow without changing it. Everything that must be right is decided by code: which questions
 * are refused or sent back, whether the records contain the fact asked for, whether the model's wording may be shown,
 * and which reminders follow. The model only words an answer when several records come close.
 */
@Service
@Primary
public class GuidedChatService extends ChatService {

    // The refusal wording ChatService uses for every campus office.
    private static final String ORIGINAL_UNCERTAIN_REPLY = "不確定，請聯絡系辦";
    // 115年3月27日, 2027年3月27日, 2027-03-27
    private static final Pattern FULL_DATE =
            Pattern.compile("(\\d{4}|\\d{3})\\s*[年/-]\\s*(\\d{1,2})\\s*[月/-]\\s*(\\d{1,2})");
    private static final Pattern MONTH = Pattern.compile("\\d{1,2}\\s*月");
    // Not deadlines: 108年12月11日教務會議修正通過, 最後更新日期 : 2026-03-10
    private static final Pattern RECORD_DATE = Pattern.compile("更新日期\\s*[:：]\\s*" + FULL_DATE
            + "|" + FULL_DATE + "\\s*日?[^；。，\\d]{0,12}(?:會議|修正|通過|發布)");

    private final FaqRepository faqRepository;
    private final QuestionRules questionRules;
    private final Scenario scenario;
    private final Clock clock;

    @Autowired
    public GuidedChatService(
            FaqRepository faqRepository,
            HybridRetrievalService hybridRetrievalService,
            FaqRelevanceGate faqRelevanceGate,
            PromptService promptService,
            OllamaService ollamaService,
            QuestionRules questionRules,
            Scenario scenario
    ) {
        this(faqRepository, hybridRetrievalService, faqRelevanceGate, promptService, ollamaService, questionRules,
                scenario, Clock.systemDefaultZone());
    }

    GuidedChatService(
            FaqRepository faqRepository,
            HybridRetrievalService hybridRetrievalService,
            FaqRelevanceGate faqRelevanceGate,
            PromptService promptService,
            OllamaService ollamaService,
            QuestionRules questionRules,
            Scenario scenario,
            Clock clock
    ) {
        // No query rewriting and no intent service: both let a model change what is searched or shown.
        super(faqRepository, hybridRetrievalService, faqRelevanceGate, null, promptService, ollamaService, null, "",
                false, 0);
        this.faqRepository = faqRepository;
        this.questionRules = questionRules;
        this.scenario = scenario;
        this.clock = clock;
    }

    @Override
    public ChatResponse chat(String message, String source) {
        // The hold only fires for one office; apply it whichever office was picked.
        if (questionRules.isHeldForReview(message)) {
            return super.chat(message, QuestionRules.HELD_OFFICE);
        }
        if (source == null) {
            return super.chat(message, null);
        }
        // Same rules as /route, for students who pick the office themselves.
        if (questionRules.isOutOfScope(message, faqRepository.findBySource(source))) {
            return new ChatResponse(uncertainReply(source), List.of(), "OutOfScope");
        }
        if (questionRules.needsTopic(message, source)) {
            return new ChatResponse("請在問題裡補上業務名稱，例如「%s」。"
                    .formatted(String.join("」「", questionRules.topicLabels(source))), List.of(), "NeedsTopic");
        }

        ChatResponse response = super.chat(message, source);
        if (response.sources().isEmpty()) {
            return response.reply().equals(ORIGINAL_UNCERTAIN_REPLY)
                    ? new ChatResponse(uncertainReply(source), response.sources(), response.retrievalMethod())
                    : response;
        }
        String answer = answer(message, source, response);
        List<String> notices = notices(message, answer, response.sources().getFirst());
        return new ChatResponse(
                notices.isEmpty() ? answer : answer + "\n\n提醒：" + String.join("\n提醒：", notices),
                response.sources(),
                response.retrievalMethod());
    }

    private String answer(String message, String source, ChatResponse response) {
        String reply = response.reply();
        if (reply.startsWith(ScenarioPromptService.UNSURE)) {
            return reply;
        }
        Optional<String> missing = questionRules.missingFact(message, response.sources());
        if (missing.isPresent()) {
            // The question may ask for more than that, so the records stay visible.
            return missing.get() + "請洽" + contact(source) + "確認。\n\n" + ScenarioPromptService.closestRecords(response.sources());
        }
        if (AnswerCheck.isSupported(reply, message, response.sources())) {
            return reply;
        }
        // The model is silent or adds something the records do not say.
        return response.sources().size() == 1 ? response.sources().getFirst().answer()
                : ScenarioPromptService.closestRecords(response.sources());
    }

    private String uncertainReply(String source) {
        return scenario.uncertainReply() != null ? scenario.uncertainReply()
                : "資料中找不到這題的答案，請洽" + contact(source) + "。";
    }

    private String contact(String source) {
        return scenario.offices().stream()
                .filter(office -> office.id().equals(source))
                .map(office -> office.contact() == null ? office.label() : office.label() + "（" + office.contact() + "）")
                .findFirst().orElse("承辦單位");
    }

    private List<String> notices(String message, String reply, SourceReference topSource) {
        List<String> notices = new ArrayList<>(questionRules.reminders(message));
        // Split records keep the id of the page they come from: CID-019.1 comes from CID-019.
        String validUntil = scenario.validUntil().get(topSource.id().split("\\.")[0]);
        if (validUntil != null && LocalDate.parse(validUntil).isBefore(LocalDate.now(clock))) {
            notices.add("這筆資料只適用到%s，已經過期，請查當期公告。".formatted(taiwanDate(LocalDate.parse(validUntil))));
        } else if (questionRules.asksForDeadline(message)) {
            // The model may answer from a lower-ranked record, so judge the date the student actually sees.
            deadlineNotice(MONTH.matcher(reply).find() ? reply : topSource.answer()).ifPresent(notices::add);
        }
        if (topSource.links().isEmpty()) {
            notices.add("這筆資料沒有附官方連結，請向承辦單位確認。");
        }
        return notices;
    }

    private Optional<String> deadlineNotice(String text) {
        String answer = RECORD_DATE.matcher(text).replaceAll("");
        LocalDate latest = null;
        Matcher matcher = FULL_DATE.matcher(answer);
        while (matcher.find()) {
            LocalDate date = toDate(matcher);
            if (date != null && (latest == null || date.isAfter(latest))) {
                latest = date;
            }
        }
        if (latest != null) {
            return latest.isBefore(LocalDate.now(clock))
                    ? Optional.of("資料中的日期（%s）已經過了，請查當學期公告。".formatted(taiwanDate(latest)))
                    : Optional.empty();
        }
        return Optional.of(MONTH.matcher(answer).find()
                ? "資料中的日期沒有標明年度，請以當學期公告為準。"
                : "資料中查不到確切日期，請查行事曆或當學期公告。");
    }

    private static String taiwanDate(LocalDate date) {
        return "%d年%d月%d日".formatted(date.getYear() - 1911, date.getMonthValue(), date.getDayOfMonth());
    }

    private static LocalDate toDate(Matcher matcher) {
        int year = Integer.parseInt(matcher.group(1));
        try {
            return LocalDate.of(year < 1911 ? year + 1911 : year,
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
        } catch (DateTimeException exception) {
            return null;
        }
    }
}
