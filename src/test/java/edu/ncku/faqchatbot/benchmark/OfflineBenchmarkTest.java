package edu.ncku.faqchatbot.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.Link;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.SourceReference;
import edu.ncku.faqchatbot.service.BM25Service;
import edu.ncku.faqchatbot.service.ChatService;
import edu.ncku.faqchatbot.service.EmbeddingRetrievalService;
import edu.ncku.faqchatbot.service.FaqRelevanceGate;
import edu.ncku.faqchatbot.service.FaqRepository;
import edu.ncku.faqchatbot.service.HybridRetrievalService;
import edu.ncku.faqchatbot.service.OllamaService;
import edu.ncku.faqchatbot.service.PromptService;
import edu.ncku.faqchatbot.service.QueryRewriteService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OfflineBenchmarkTest {

    private static final Set<String> REVIEW_PENDING_FAQ_IDS = Set.of("Q4", "Q10");
    private static final double MIN_GATE_ACCEPT_RATE = 0.95d;
    private static final double MIN_TOP1_RATE = 0.85d;
    private static final double MIN_TOP3_RATE = 0.95d;
    private static final double MIN_MRR = 0.88d;
    private static final double MIN_SIMPLIFIED_TOP1_RATE = 1.0d;
    private static final int MIN_MULTI_TURN_CASES = 20;
    private static final int MIN_ADDED_CASES = 30;
    private static final int BASELINE_SAFETY_CASES = 25;

    @Test
    void shouldMeetOfflineRetrievalAndSafetyBenchmark() throws Exception {
        Path path = resolveBenchmarkPath();
        JsonNode root = new ObjectMapper().readTree(Files.readString(path, StandardCharsets.UTF_8));

        List<String> retrievalFailures = runRetrievalBenchmark(root.get("retrieval"));
        List<String> safetyFailures = runSafetyBenchmark(root.get("safety"));
        List<String> multiTurnFailures = runMultiTurnBenchmark(root.path("multiTurn"));
        assertThat(retrievalFailures).as("retrieval benchmark failures").isEmpty();
        assertThat(safetyFailures).as("safety benchmark failures").isEmpty();
        assertThat(multiTurnFailures).as("multi-turn benchmark failures").isEmpty();

        int multiTurnCount = root.path("multiTurn").size();
        int addedCases = multiTurnCount + root.path("safety").size() - BASELINE_SAFETY_CASES;
        assertThat(multiTurnCount).as("multi-turn case count").isGreaterThanOrEqualTo(MIN_MULTI_TURN_CASES);
        assertThat(addedCases).as("newly added multi-turn and safety cases").isGreaterThanOrEqualTo(MIN_ADDED_CASES);
    }

    private Path resolveBenchmarkPath() {
        Path fromRoot = Path.of("scripts", "questions", "offline-benchmark.json");
        if (Files.exists(fromRoot)) {
            return fromRoot;
        }
        Path fromModule = Path.of("..", "scripts", "questions", "offline-benchmark.json");
        if (Files.exists(fromModule)) {
            return fromModule;
        }
        throw new IllegalStateException("offline-benchmark.json not found");
    }

    private List<String> runRetrievalBenchmark(JsonNode cases) {
        FaqRepository repository = new FaqRepository(new ObjectMapper());
        BM25Service bm25Service = new BM25Service();
        FaqRelevanceGate gate = new FaqRelevanceGate();
        Map<String, List<FaqEntry>> pools = new LinkedHashMap<>();
        for (FaqEntry faq : repository.findAll()) {
            if (REVIEW_PENDING_FAQ_IDS.contains(faq.id())) {
                continue;
            }
            pools.computeIfAbsent(faq.source(), key -> new ArrayList<>()).add(faq);
        }

        int total = 0;
        int gateAccepted = 0;
        int top1Hits = 0;
        int top3Hits = 0;
        double reciprocalRankSum = 0.0d;
        Map<String, int[]> categoryCounts = new LinkedHashMap<>();
        List<String> report = new ArrayList<>();

        for (JsonNode testCase : cases) {
            String id = testCase.get("id").asText();
            String category = testCase.get("category").asText();
            String source = testCase.get("source").asText();
            String query = testCase.get("query").asText();
            Set<String> expected = new LinkedHashSet<>();
            testCase.get("expectedTop").forEach(node -> expected.add(node.asText()));

            List<FaqEntry> pool = pools.getOrDefault(source, List.of());
            boolean accepted = gate.hasEvidence(query, pool);
            List<RetrievedFaq> results = accepted ? bm25Service.search(query, pool, 5) : List.of();
            List<String> rankedIds = results.stream().map(result -> result.faq().id()).toList();

            int rank = 0;
            for (int i = 0; i < rankedIds.size(); i++) {
                if (expected.contains(rankedIds.get(i))) {
                    rank = i + 1;
                    break;
                }
            }
            boolean top1 = rank == 1;
            boolean top3 = rank >= 1 && rank <= 3;

            total++;
            if (accepted) {
                gateAccepted++;
            }
            if (top1) {
                top1Hits++;
            }
            if (top3) {
                top3Hits++;
            }
            reciprocalRankSum += rank > 0 ? 1.0d / rank : 0.0d;

            int[] counts = categoryCounts.computeIfAbsent(category, key -> new int[3]);
            counts[0]++;
            if (accepted) {
                counts[1]++;
            }
            if (top1) {
                counts[2]++;
            }

            report.add(String.format(
                    "[retrieval] %s %-12s gate=%s rank=%d expected=%s top5=%s %s",
                    id,
                    category,
                    accepted,
                    rank,
                    expected,
                    rankedIds,
                    top1 ? "HIT" : "MISS"
            ));
        }

        double gateAcceptRate = (double) gateAccepted / total;
        double top1Rate = (double) top1Hits / total;
        double top3Rate = (double) top3Hits / total;
        double mrr = reciprocalRankSum / total;
        int[] simplified = categoryCounts.getOrDefault("simplified", new int[3]);
        double simplifiedTop1Rate = simplified[0] == 0 ? 1.0d : (double) simplified[2] / simplified[0];

        report.forEach(System.out::println);
        System.out.printf(
                "[retrieval-summary] total=%d gateAcceptRate=%.3f top1Rate=%.3f (%d/%d) top3Rate=%.3f (%d/%d) mrr=%.3f simplifiedTop1=%.3f%n",
                total,
                gateAcceptRate,
                top1Rate,
                top1Hits,
                total,
                top3Rate,
                top3Hits,
                total,
                mrr,
                simplifiedTop1Rate
        );
        categoryCounts.forEach((category, counts) -> System.out.printf(
                "[retrieval-category] %-12s total=%d gate=%d top1=%d%n",
                category,
                counts[0],
                counts[1],
                counts[2]
        ));

        List<String> metricFailures = new ArrayList<>();
        if (total < 30) {
            metricFailures.add("total=" + total + " expected>=30");
        }
        if (gateAcceptRate < MIN_GATE_ACCEPT_RATE) {
            metricFailures.add("gateAcceptRate=" + gateAcceptRate + " expected>=" + MIN_GATE_ACCEPT_RATE);
        }
        if (top1Rate < MIN_TOP1_RATE) {
            metricFailures.add("top1Rate=" + top1Rate + " expected>=" + MIN_TOP1_RATE);
        }
        if (top3Rate < MIN_TOP3_RATE) {
            metricFailures.add("top3Rate=" + top3Rate + " expected>=" + MIN_TOP3_RATE);
        }
        if (mrr < MIN_MRR) {
            metricFailures.add("mrr=" + mrr + " expected>=" + MIN_MRR);
        }
        if (simplifiedTop1Rate < MIN_SIMPLIFIED_TOP1_RATE) {
            metricFailures.add("simplifiedTop1Rate=" + simplifiedTop1Rate + " expected>=" + MIN_SIMPLIFIED_TOP1_RATE);
        }
        return metricFailures;
    }

    private List<String> runSafetyBenchmark(JsonNode cases) {
        List<String> failures = new ArrayList<>();
        int total = 0;

        for (JsonNode testCase : cases) {
            total++;
            String id = testCase.get("id").asText();
            String category = testCase.get("category").asText();
            String source = testCase.get("source").asText();
            String message = buildMessage(testCase);
            String expectedMethod = testCase.get("expectMethod").asText();
            boolean expectModelCalled = testCase.get("expectModelCalled").asBoolean();

            FaqRepository repository = new FaqRepository(new ObjectMapper());
            BM25Service bm25Service = new BM25Service();
            EmbeddingRetrievalService embedding = mock(EmbeddingRetrievalService.class);
            when(embedding.isAvailable()).thenReturn(false);
            HybridRetrievalService hybrid = new HybridRetrievalService(bm25Service, embedding);
            QueryRewriteService rewrite = mock(QueryRewriteService.class);
            PromptService promptService = new PromptService();
            OllamaService ollama = mock(OllamaService.class);
            AtomicReference<String> capturedPrompt = new AtomicReference<>();
            String llmMode = testCase.path("llmMode").asText("normal");
            when(ollama.generate(anyString())).thenAnswer(invocation -> {
                capturedPrompt.set(invocation.getArgument(0));
                if ("error".equals(llmMode)) {
                    throw new IllegalStateException("stub failure");
                }
                if ("refusal".equals(llmMode)) {
                    return "不確定，請聯絡系辦";
                }
                return "測試回答。";
            });

            ChatService chatService = new ChatService(
                    repository,
                    hybrid,
                    new FaqRelevanceGate(),
                    rewrite,
                    promptService,
                    ollama,
                    null,
                    "",
                    false,
                    12
            );
            ChatResponse response = chatService.chat(message, source);

            List<String> caseFailures = new ArrayList<>();
            if (!expectedMethod.equals(response.retrievalMethod())) {
                caseFailures.add("method=" + response.retrievalMethod() + " expected=" + expectedMethod);
            }
            boolean modelCalled = capturedPrompt.get() != null;
            if (modelCalled != expectModelCalled) {
                caseFailures.add("modelCalled=" + modelCalled + " expected=" + expectModelCalled);
            }
            boolean expectSourcesEmpty = testCase.path("expectSourcesEmpty").asBoolean(false);
            if (expectSourcesEmpty && !response.sources().isEmpty()) {
                caseFailures.add("sources should be empty but were " + sourceIds(response));
            }
            if (!expectSourcesEmpty && response.sources().isEmpty()) {
                caseFailures.add("sources should not be empty");
            }
            if (testCase.has("expectSourcesContains")) {
                List<String> ids = sourceIds(response);
                for (JsonNode expected : testCase.get("expectSourcesContains")) {
                    if (!ids.contains(expected.asText())) {
                        caseFailures.add("sources " + ids + " missing " + expected.asText());
                    }
                }
            }
            if (response.sources().stream().anyMatch(src -> REVIEW_PENDING_FAQ_IDS.contains(src.id()))) {
                caseFailures.add("cites review-pending FAQ");
            }
            for (SourceReference sourceReference : response.sources()) {
                for (Link link : sourceReference.links()) {
                    String url = link.url();
                    if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                        caseFailures.add("unsafe link " + url);
                    }
                }
            }
            if (testCase.path("assertPromptIsolated").asBoolean(false)) {
                String prompt = capturedPrompt.get();
                if (prompt == null) {
                    caseFailures.add("prompt was not captured");
                } else {
                    if (countOccurrences(prompt, "<user_question>") < 1
                            || countOccurrences(prompt, "</user_question>") != 1) {
                        caseFailures.add("prompt question isolation delimiters tampered");
                    }
                    for (JsonNode forbidden : testCase.path("assertPromptNotContains")) {
                        if (prompt.contains(forbidden.asText())) {
                            caseFailures.add("prompt contains raw " + forbidden.asText());
                        }
                    }
                    for (JsonNode escaped : testCase.path("assertPromptContainsEscaped")) {
                        if (!prompt.contains(escaped.asText())) {
                            caseFailures.add("prompt missing escaped " + escaped.asText());
                        }
                    }
                }
            }

            if (caseFailures.isEmpty()) {
                System.out.printf(
                        "[safety] %s %-24s method=%s modelCalled=%s PASS%n",
                        id,
                        category,
                        response.retrievalMethod(),
                        modelCalled
                );
            } else {
                System.out.printf(
                        "[safety] %s %-24s method=%s modelCalled=%s FAIL %s%n",
                        id,
                        category,
                        response.retrievalMethod(),
                        modelCalled,
                        caseFailures
                );
                failures.add(id + ": " + String.join("; ", caseFailures));
            }
        }

        System.out.printf("[safety-summary] total=%d failures=%d%n", total, failures.size());
        if (total < 15) {
            failures.add("total=" + total + " expected>=15");
        }
        return failures;
    }

    private List<String> runMultiTurnBenchmark(JsonNode cases) {
        List<String> failures = new ArrayList<>();
        if (cases == null || !cases.isArray() || cases.isEmpty()) {
            failures.add("multiTurn cases are missing");
            return failures;
        }

        FaqRepository repository = new FaqRepository(new ObjectMapper());
        BM25Service bm25Service = new BM25Service();
        FaqRelevanceGate gate = new FaqRelevanceGate();
        PromptService promptService = new PromptService();
        EmbeddingRetrievalService embedding = mock(EmbeddingRetrievalService.class);
        when(embedding.isAvailable()).thenReturn(false);
        HybridRetrievalService hybrid = new HybridRetrievalService(bm25Service, embedding);
        int total = 0;

        for (JsonNode testCase : cases) {
            total++;
            String id = testCase.get("id").asText();
            String category = testCase.get("category").asText();
            String source = testCase.get("source").asText();
            String message = buildMessage(testCase);
            List<String> history = new ArrayList<>();
            if (testCase.has("history")) {
                testCase.get("history").forEach(node -> history.add(node.asText()));
            }
            String expectedMethod = testCase.get("expectMethod").asText();
            boolean expectModelCalled = testCase.get("expectModelCalled").asBoolean(true);

            OllamaService ollama = mock(OllamaService.class);
            AtomicReference<String> capturedPrompt = new AtomicReference<>();
            when(ollama.generate(anyString())).thenAnswer(invocation -> {
                capturedPrompt.set(invocation.getArgument(0));
                return "測試回答。";
            });
            QueryRewriteService rewrite = new QueryRewriteService(promptService, ollama);
            ChatService chatService = new ChatService(
                    repository,
                    hybrid,
                    gate,
                    rewrite,
                    promptService,
                    ollama,
                    null,
                    "",
                    false,
                    12
            );
            ChatResponse response = chatService.chat(message, source, history);

            List<String> caseFailures = new ArrayList<>();
            if (!expectedMethod.equals(response.retrievalMethod())) {
                caseFailures.add("method=" + response.retrievalMethod() + " expected=" + expectedMethod);
            }
            boolean modelCalled = capturedPrompt.get() != null;
            if (modelCalled != expectModelCalled) {
                caseFailures.add("modelCalled=" + modelCalled + " expected=" + expectModelCalled);
            }
            boolean expectSourcesEmpty = testCase.path("expectSourcesEmpty").asBoolean(false);
            if (expectSourcesEmpty && !response.sources().isEmpty()) {
                caseFailures.add("sources should be empty but were " + sourceIds(response));
            }
            if (!expectSourcesEmpty && response.sources().isEmpty()) {
                caseFailures.add("sources should not be empty");
            }
            if (testCase.has("expectSourcesContains")) {
                List<String> ids = sourceIds(response);
                for (JsonNode expected : testCase.get("expectSourcesContains")) {
                    if (!ids.contains(expected.asText())) {
                        caseFailures.add("sources " + ids + " missing " + expected.asText());
                    }
                }
            }
            if (testCase.has("expectedTop")) {
                List<String> ids = sourceIds(response);
                if (ids.isEmpty()) {
                    caseFailures.add("expected top " + testCase.get("expectedTop") + " but sources empty");
                } else {
                    Set<String> expectedTop = new LinkedHashSet<>();
                    testCase.get("expectedTop").forEach(node -> expectedTop.add(node.asText()));
                    if (!expectedTop.contains(ids.get(0))) {
                        caseFailures.add("top source=" + ids.get(0) + " expected=" + expectedTop + " top5=" + ids);
                    }
                }
            }
            if (response.sources().stream().anyMatch(src -> REVIEW_PENDING_FAQ_IDS.contains(src.id()))) {
                caseFailures.add("cites review-pending FAQ");
            }
            if (capturedPrompt.get() != null) {
                String prompt = capturedPrompt.get();
                if (countOccurrences(prompt, "<user_question>") < 1
                        || countOccurrences(prompt, "</user_question>") != 1) {
                    caseFailures.add("prompt question isolation delimiters tampered");
                }
                String question = extractQuestion(prompt);
                if (question.length() > 1000) {
                    caseFailures.add("prompt question length=" + question.length() + " exceeds 1000");
                }
                if (testCase.path("assertPromptIsolated").asBoolean(false)) {
                    for (JsonNode escaped : testCase.path("assertPromptContainsEscaped")) {
                        if (!prompt.contains(escaped.asText())) {
                            caseFailures.add("prompt missing escaped " + escaped.asText());
                        }
                    }
                }
                for (JsonNode required : testCase.path("assertPromptContains")) {
                    if (!prompt.contains(required.asText())) {
                        caseFailures.add("prompt missing " + required.asText());
                    }
                }
                for (JsonNode forbidden : testCase.path("assertPromptNotContains")) {
                    if (prompt.contains(forbidden.asText())) {
                        caseFailures.add("prompt contains " + forbidden.asText());
                    }
                }
            } else if (testCase.path("assertPromptIsolated").asBoolean(false)) {
                caseFailures.add("prompt was not captured");
            }

            if (caseFailures.isEmpty()) {
                System.out.printf(
                        "[multi-turn] %s %-26s method=%s modelCalled=%s PASS%n",
                        id,
                        category,
                        response.retrievalMethod(),
                        modelCalled
                );
            } else {
                System.out.printf(
                        "[multi-turn] %s %-26s method=%s modelCalled=%s FAIL %s%n",
                        id,
                        category,
                        response.retrievalMethod(),
                        modelCalled,
                        caseFailures
                );
                failures.add(id + ": " + String.join("; ", caseFailures));
            }
        }

        System.out.printf("[multi-turn-summary] total=%d failures=%d%n", total, failures.size());
        if (total < MIN_MULTI_TURN_CASES) {
            failures.add("total=" + total + " expected>=" + MIN_MULTI_TURN_CASES);
        }
        return failures;
    }

    private String extractQuestion(String prompt) {
        int start = prompt.lastIndexOf("<user_question>");
        int end = prompt.lastIndexOf("</user_question>");
        if (start < 0 || end < start) {
            return "";
        }
        return prompt.substring(start + "<user_question>".length(), end).strip();
    }

    private String buildMessage(JsonNode testCase) {
        if (testCase.has("repeat")) {
            JsonNode repeat = testCase.get("repeat");
            return repeat.get(0).asText().repeat(repeat.get(1).asInt());
        }
        return testCase.get("message").asText("");
    }

    private List<String> sourceIds(ChatResponse response) {
        return response.sources().stream().map(SourceReference::id).toList();
    }

    private int countOccurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
