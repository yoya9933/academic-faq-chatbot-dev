package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.IntentResponse;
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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final Set<String> KNOWN_SOURCES = Set.of("彈性學制辦公室", "註冊組", "課務組", "體育室", "綜合業務組");

    private final FaqRepository faqRepository;
    private final HybridRetrievalService hybridRetrievalService;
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
        this.queryRewriteService = queryRewriteService;
        this.promptService = promptService;
        this.ollamaService = ollamaService;
        this.restTemplate = restTemplate;
        this.intentServiceUrl = normalizeUrl(intentServiceUrl);
        this.queryRewriteEnabled = queryRewriteEnabled;
        this.queryRewriteMinChars = queryRewriteMinChars;
    }

    public ChatResponse chat(String message, String source) {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        log.info("[chat:{}] received source={} messageLength={}", requestId, safeSource(source), safeLength(message));

        IntentResponse intentResponse = classifyIntent(message);
        log.info("[chat:{}] intent={}", requestId, intentResponse.getIntent());

        List<FaqEntry> faqs = faqRepository.findBySource(source);
        String retrievalQuery = shouldRewrite(message) ? queryRewriteService.rewrite(message, source) : message;
        if (!message.equals(retrievalQuery)) {
            log.info(
                    "[chat:{}] query rewrite applied originalLength={} rewrittenLength={}",
                    requestId,
                    safeLength(message),
                    safeLength(retrievalQuery)
            );
        }

        boolean hybridAvailable = hybridRetrievalService.isHybridAvailable();
        String retrievalMethod = hybridAvailable ? "Hybrid" : "BM25";
        List<RetrievedFaq> matches = hybridRetrievalService.search(retrievalQuery, faqs, 5);
        matches.forEach(m -> log.info(
                "[chat:{}] match {} score={}",
                requestId,
                m.faq().id(),
                String.format("%.4f", m.score())
        ));

        List<RetrievedFaq> promptMatches = selectPromptMatches(matches);
        String prompt = promptService.buildPrompt(message, promptMatches);
        String reply = ollamaService.generate(prompt);
        reply = applyIntentStrategy(reply, message, intentResponse);
        log.info("[chat:{}] completed retrievalMethod={} replyLength={}", requestId, retrievalMethod, safeLength(reply));

        List<SourceReference> sources = matches.stream()
                .map(match -> new SourceReference(
                        match.faq().id(),
                        match.faq().question(),
                        match.faq().answer(),
                        round(match.score()),
                        match.faq().links() != null ? match.faq().links() : List.of()
                ))
                .toList();

        return new ChatResponse(reply, sources, retrievalMethod);
    }

    public IntentResponse classifyIntent(String question) {
        if (intentServiceUrl == null || restTemplate == null) {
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
            log.warn("[chat] intent classification failed: {}", exception.getMessage());
            return defaultIntentResponse();
        }
    }

    private boolean shouldRewrite(String message) {
        if (!queryRewriteEnabled || message == null) {
            return false;
        }

        return message.strip().length() >= queryRewriteMinChars;
    }

    private List<RetrievedFaq> selectPromptMatches(List<RetrievedFaq> matches) {
        if (matches.isEmpty()) {
            return matches;
        }

        RetrievedFaq topMatch = matches.getFirst();
        if (topMatch.score() >= 0.98d) {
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
