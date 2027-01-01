package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.IntentResponse;
import edu.ncku.faqchatbot.model.Link;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.SourceReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final Set<String> KNOWN_SOURCES = Set.of("彈性學制辦公室", "註冊組", "課務組", "體育室", "綜合業務組");
    // See docs/faq-review.md: conflicting policy records are held for manual review.
    private static final Set<String> REVIEW_PENDING_FAQ_IDS = Set.of("Q4", "Q10");
    private static final String UNCERTAIN_REPLY = "不確定，請聯絡系辦";
    private static final String UNVERIFIED_REPLY =
            "目前查不到這項說法的可靠依據，請勿採信，並以學校或承辦單位正式公告為準。";
    private static final String POLICY_REVIEW_REPLY =
            "校學士與雙主修／輔系的併行申請規定尚待人工確認，請洽成大彈性學制推動辦公室。";
    private static final int MAX_MESSAGE_LENGTH = 500;

    private final FaqRepository faqRepository;
    private final HybridRetrievalService hybridRetrievalService;
    private final FaqRelevanceGate faqRelevanceGate;
    private final QueryRewriteService queryRewriteService;
    private final PromptService promptService;
    private final OllamaService ollamaService;
    private final RestTemplate restTemplate;
    private final String intentServiceUrl;
    private final boolean queryRewriteEnabled;
    private final int queryRewriteMinChars;

    public ChatService(
            FaqRepository faqRepository,
            HybridRetrievalService hybridRetrievalService,
            FaqRelevanceGate faqRelevanceGate,
            QueryRewriteService queryRewriteService,
            PromptService promptService,
            OllamaService ollamaService,
            RestTemplate restTemplate,
            @Value("${intent-service.url:}") String intentServiceUrl,
            @Value("${chatbot.query-rewrite.enabled:false}") boolean queryRewriteEnabled,
            @Value("${chatbot.query-rewrite.min-chars:12}") int queryRewriteMinChars
    ) {
        this.faqRepository = faqRepository;
        this.hybridRetrievalService = hybridRetrievalService;
        this.faqRelevanceGate = faqRelevanceGate;
        this.queryRewriteService = queryRewriteService;
        this.promptService = promptService;
        this.ollamaService = ollamaService;
        this.restTemplate = restTemplate;
        this.intentServiceUrl = normalizeUrl(intentServiceUrl);
        this.queryRewriteEnabled = queryRewriteEnabled;
        this.queryRewriteMinChars = queryRewriteMinChars;
    }

    public ChatResponse chat(String message, String source) {
        return chat(message, source, List.of());
    }

    public ChatResponse chat(String message, String source, List<String> history) {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        log.info(
                "[chat:{}] received source={} messageLength={} historySize={}",
                requestId,
                safeSource(source),
                safeLength(message),
                history == null ? 0 : history.size()
        );

        String sanitizedMessage = sanitizeMessage(message);
        if (sanitizedMessage == null
                || sanitizedMessage.isEmpty()
                || message.length() > MAX_MESSAGE_LENGTH) {
            return abstain(UNCERTAIN_REPLY, "InvalidInput");
        }

        if (source == null || !KNOWN_SOURCES.contains(source)) {
            return abstain(UNCERTAIN_REPLY, "UnknownSource");
        }

        String resolvedMessage = sanitizedMessage;
        if (history != null && !history.isEmpty()) {
            String resolved = queryRewriteService.resolveFollowUp(sanitizedMessage, history);
            if (resolved != null && !resolved.isBlank()) {
                resolvedMessage = resolved;
            }
        }
        if (requiresPolicyReview(resolvedMessage, source)) {
            return abstain(POLICY_REVIEW_REPLY, "ManualReview");
        }

        // Never provide contradictory unreviewed FAQ records to the LLM.
        List<FaqEntry> faqs = faqRepository.findBySource(source).stream()
                .filter(faq -> faq != null && !REVIEW_PENDING_FAQ_IDS.contains(faq.id()))
                .toList();
        // Inspect the resolved question before LLM rewriting can insert keywords.
        FaqRelevanceGate.Decision decision = faqRelevanceGate.evaluate(resolvedMessage, faqs);
        if (decision == FaqRelevanceGate.Decision.UNVERIFIED_CLAIM) {
            return abstain(UNVERIFIED_REPLY, "UnverifiedClaim");
        }
        if (decision != FaqRelevanceGate.Decision.ACCEPT) {
            return abstain(UNCERTAIN_REPLY, "NoEvidence");
        }
        if (!resolvedMessage.equals(sanitizedMessage)) {
            log.info(
                    "[chat:{}] follow-up resolved originalLength={} resolvedLength={}",
                    requestId,
                    safeLength(sanitizedMessage),
                    safeLength(resolvedMessage)
            );
        }

        IntentResponse intentResponse = classifyIntent(resolvedMessage);
        log.info("[chat:{}] intent={}", requestId, intentResponse.getIntent());

        String retrievalQuery = shouldRewrite(resolvedMessage)
                ? queryRewriteService.rewrite(resolvedMessage, source)
                : resolvedMessage;
        if (!resolvedMessage.equals(retrievalQuery)) {
            log.info(
                    "[chat:{}] query rewrite applied originalLength={} rewrittenLength={}",
                    requestId,
                    safeLength(resolvedMessage),
                    safeLength(retrievalQuery)
            );
        }

        HybridRetrievalService.SearchResult retrieval =
                hybridRetrievalService.searchWithMethod(retrievalQuery, faqs, 5);
        String retrievalMethod = retrieval.method();
        boolean hybridAvailable = "Hybrid".equals(retrievalMethod);
        List<RetrievedFaq> matches = retrieval.matches();
        if (matches.isEmpty()) {
            return abstain(UNCERTAIN_REPLY, "NoMatch");
        }
        matches.forEach(m -> log.info(
                "[chat:{}] match {} score={}",
                requestId,
                m.faq().id(),
                String.format("%.4f", m.score())
        ));

        List<RetrievedFaq> promptMatches = selectPromptMatches(matches, hybridAvailable);
        String prompt = promptService.buildPrompt(resolvedMessage, promptMatches);
        String reply;
        try {
            reply = ollamaService.generate(prompt);
        } catch (RuntimeException exception) {
            log.warn("[chat:{}] answer generation failed: {}", requestId, exception.getClass().getSimpleName());
            return abstain(UNCERTAIN_REPLY, "LLMUnavailable");
        }
        if (reply == null || reply.isBlank() || UNCERTAIN_REPLY.equals(reply.trim())) {
            return abstain(UNCERTAIN_REPLY, "LLMRefusal");
        }
        reply = applyIntentStrategy(reply, resolvedMessage, intentResponse);
        log.info("[chat:{}] completed retrievalMethod={} replyLength={}", requestId, retrievalMethod, safeLength(reply));

        // Cite only FAQs provided to the answer model, never incidental retrieval matches.
        List<SourceReference> sources = promptMatches.stream()
                .map(match -> new SourceReference(
                        match.faq().id(),
                        match.faq().question(),
                        match.faq().answer(),
                        round(match.score()),
                        safeLinks(match.faq().links())
                ))
                .toList();

        return new ChatResponse(reply, sources, retrievalMethod);
    }

    private ChatResponse abstain(String reply, String method) {
        return new ChatResponse(reply, List.of(), method);
    }

    private boolean requiresPolicyReview(String question, String source) {
        if (!"彈性學制辦公室".equals(source) || question == null) {
            return false;
        }
        String normalized = TextNormalizer.compact(question);
        boolean concernsOtherDegree = normalized.contains("雙主修") || normalized.contains("輔系");
        boolean concernsSchoolBachelor = normalized.contains("校學士") || normalized.contains("雙學士") || normalized.contains("彈性學制");
        boolean comparesDefinitions = List.of("差別", "差異", "等同", "有何不同", "一樣嗎")
                .stream().anyMatch(normalized::contains);
        boolean concernsApplication = List.of("申請", "放棄", "保留", "維持", "同時", "一起", "並行", "兼修", "資格", "可以", "能否", "能不能")
                .stream().anyMatch(normalized::contains);
        return concernsOtherDegree && concernsSchoolBachelor && concernsApplication && !comparesDefinitions;
    }

    public IntentResponse classifyIntent(String question) {
        if (question == null || question.isBlank() || intentServiceUrl == null || restTemplate == null) {
            return defaultIntentResponse();
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, String>> entity = new HttpEntity<>(Map.of("question", question), headers);

        try {
            IntentResponse response = restTemplate.postForObject(
                    intentServiceUrl + "/classify",
                    entity,
                    IntentResponse.class
            );
            if (response == null || response.getIntent() == null || response.getIntent().isBlank()) {
                return defaultIntentResponse();
            }
            if (response.getEntities() == null) {
                response.setEntities(Map.of());
            }
            return response;
        } catch (RestClientException exception) {
            log.warn("[chat] intent classification failed: {}", exception.getClass().getSimpleName());
            return defaultIntentResponse();
        } catch (RuntimeException exception) {
            log.warn("[chat] intent classification failed: {}", exception.getClass().getSimpleName());
            return defaultIntentResponse();
        }
    }

    private boolean shouldRewrite(String message) {
        if (!queryRewriteEnabled || message == null) {
            return false;
        }

        return message.strip().length() >= queryRewriteMinChars;
    }

    private List<RetrievedFaq> selectPromptMatches(List<RetrievedFaq> matches, boolean hybridAvailable) {
        if (matches.isEmpty()) {
            return matches;
        }

        RetrievedFaq topMatch = matches.getFirst();
        // BM25 scores are unbounded, while Hybrid scores are normalized.
        // Do not apply the Hybrid cutoff to raw BM25 results.
        if (hybridAvailable && topMatch.score() >= 0.98d) {
            return List.of(topMatch);
        }

        return matches;
    }

    private String applyIntentStrategy(String reply, String message, IntentResponse intentResponse) {
        if ("leave_extension".equals(intentResponse.getIntent())
                && booleanEntity(intentResponse, "has_leave_history")
                && mentionsLeave(message)) {
            return reply + "\n\n提醒：你提到已有休學紀錄，延長休學通常會受累計休學年限與申請期限限制，請盡快向教務處或系辦確認可申請期間與應備文件。";
        }

        if ("graduation_check".equals(intentResponse.getIntent())) {
            return reply + "\n\n提醒：畢業資格通常需要同時確認總學分、必修/選修學分、抵免、超修與系所門檻；建議以教務系統學分審查結果及系辦確認為準。";
        }

        return reply;
    }

    private boolean mentionsLeave(String message) {
        return message != null && (
                message.contains("休學")
                        || message.contains("延休")
                        || message.contains("再休")
                        || message.contains("繼續休")
                        || message.contains("復學")
        );
    }

    private boolean booleanEntity(IntentResponse intentResponse, String name) {
        Object value = intentResponse.getEntities() != null ? intentResponse.getEntities().get(name) : null;
        return Boolean.TRUE.equals(value);
    }

    private IntentResponse defaultIntentResponse() {
        return new IntentResponse("other", Map.of(), "intent-service unavailable or disabled");
    }

    private String normalizeUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String sanitizeMessage(String message) {
        if (message == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder(message.length());
        for (int i = 0; i < message.length(); i++) {
            char ch = message.charAt(i);
            if (Character.isISOControl(ch) || Character.isWhitespace(ch) || Character.getType(ch) == Character.FORMAT) {
                cleaned.append(' ');
            } else {
                cleaned.append(ch);
            }
        }
        return cleaned.toString().replaceAll(" +", " ").strip();
    }

    private List<Link> safeLinks(List<Link> links) {
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        return links.stream()
                .filter(Objects::nonNull)
                .filter(link -> isSafeHttpUrl(link.url()))
                .map(link -> new Link(
                        link.label() == null || link.label().isBlank() ? "相關連結" : link.label().strip(),
                        link.url().strip()
                ))
                .toList();
    }

    private boolean isSafeHttpUrl(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String candidate = value.strip();
        if (candidate.chars().anyMatch(ch -> Character.isWhitespace(ch) || Character.isISOControl(ch))) {
            return false;
        }
        try {
            URL url = new URL(candidate);
            String protocol = url.getProtocol();
            return ("http".equalsIgnoreCase(protocol) || "https".equalsIgnoreCase(protocol))
                    && url.getHost() != null
                    && !url.getHost().isBlank();
        } catch (MalformedURLException exception) {
            return false;
        }
    }

    private double round(double value) {
        return Math.round(value * 100.0d) / 100.0d;
    }

    private int safeLength(String value) {
        return value != null ? value.length() : 0;
    }

    private String safeSource(String source) {
        if (source == null || source.isBlank()) {
            return "blank";
        }
        return KNOWN_SOURCES.contains(source) ? source : "custom";
    }
}
