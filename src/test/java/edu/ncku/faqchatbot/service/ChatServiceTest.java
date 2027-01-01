package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.IntentResponse;
import edu.ncku.faqchatbot.model.Link;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private FaqRepository faqRepository;

    @Mock
    private BM25Service bm25Service;

    @Mock
    private HybridRetrievalService hybridRetrievalService;

    @Mock
    private QueryRewriteService queryRewriteService;

    @Mock
    private PromptService promptService;

    @Mock
    private OllamaService ollamaService;

    @Mock
    private RestTemplate restTemplate;

    @Test
    void shouldUseRewrittenQueryForRetrievalButOriginalQuestionForAnswerPrompt() {
        FaqEntry faq = new FaqEntry(
                "Q1",
                "彈性學制辦公室",
                "升大四的學生可以申請校學士嗎？",
                "不可以。",
                List.of("申請", "大四", "校學士"),
                List.of()
        );

        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(queryRewriteService.rewrite("我今年大三，我明年能申請校學士嗎？", "彈性學制辦公室"))
                .thenReturn("升大四的學生可以申請校學士嗎？");
        when(hybridRetrievalService.searchWithMethod("升大四的學生可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(new RetrievedFaq(faq, 1.5d)), "BM25"));
        when(promptService.buildPrompt("我今年大三，我明年能申請校學士嗎？", List.of(new RetrievedFaq(faq, 1.5d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("不可以。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                new FaqRelevanceGate(),
                queryRewriteService,
                promptService,
                ollamaService,
                null,
                "",
                true,
                12
        );

        var response = chatService.chat("我今年大三，我明年能申請校學士嗎？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("不可以。");
        assertThat(response.sources()).extracting(source -> source.id()).containsExactly("Q1");
        assertThat(response.retrievalMethod()).isEqualTo("BM25");
        verify(hybridRetrievalService).searchWithMethod("升大四的學生可以申請校學士嗎？", List.of(faq), 5);
        verify(promptService).buildPrompt("我今年大三，我明年能申請校學士嗎？", List.of(new RetrievedFaq(faq, 1.5d)));
    }

    @Test
    void shouldSkipRewriteWhenFlagDisabled() {
        FaqEntry faq = new FaqEntry(
                "Q5",
                "彈性學制辦公室",
                "校學士修課規劃何時審查？",
                "課表不需另審。",
                List.of("雙主修", "申請"),
                List.of()
        );

        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod("校學士修課規劃何時審查？", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(new RetrievedFaq(faq, 1.2d)), "Hybrid"));
        when(promptService.buildPrompt("校學士修課規劃何時審查？", List.of(new RetrievedFaq(faq, 1.2d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("課表不需另審。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                new FaqRelevanceGate(),
                queryRewriteService,
                promptService,
                ollamaService,
                null,
                "",
                false,
                12
        );

        var response = chatService.chat("校學士修課規劃何時審查？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("課表不需另審。");
        assertThat(response.retrievalMethod()).isEqualTo("Hybrid");
        verify(queryRewriteService, never()).rewrite(anyString(), anyString());
        verify(hybridRetrievalService).searchWithMethod("校學士修課規劃何時審查？", List.of(faq), 5);
    }

    @Test
    void shouldSkipRewriteForShortQuestions() {
        FaqEntry faq = new FaqEntry(
                "Q5",
                "彈性學制辦公室",
                "校學士是什麼？",
                "校學士是彈性跨域學習制度。",
                List.of("校學士"),
                List.of()
        );

        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod("校學士？", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(new RetrievedFaq(faq, 1.0d)), "Hybrid"));
        when(promptService.buildPrompt("校學士？", List.of(new RetrievedFaq(faq, 1.0d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("校學士是彈性跨域學習制度。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                new FaqRelevanceGate(),
                queryRewriteService,
                promptService,
                ollamaService,
                null,
                "",
                true,
                12
        );

        var response = chatService.chat("校學士？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("校學士是彈性跨域學習制度。");
        verify(queryRewriteService, never()).rewrite(anyString(), anyString());
        verify(hybridRetrievalService).searchWithMethod("校學士？", List.of(faq), 5);
    }

    @Test
    void shouldNotAppendLeaveReminderWhenIntentIsMisclassifiedButQuestionDoesNotMentionLeave() {
        FaqEntry faq = new FaqEntry(
                "Q1",
                "彈性學制辦公室",
                "升大四的學生可以申請校學士嗎？",
                "不可以。僅限大學部一年級至三年級學生申請。",
                List.of("申請", "大四", "校學士"),
                List.of()
        );
        String question = "我今年大三，再等一年可以申請校學士嗎?";

        when(restTemplate.postForObject(anyString(), any(), any()))
                .thenReturn(new IntentResponse(
                        "leave_extension",
                        Map.of("has_leave_history", true),
                        "misclassified"
                ));
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(queryRewriteService.rewrite(question, "彈性學制辦公室"))
                .thenReturn("升大四的學生可以申請校學士嗎？");
        when(hybridRetrievalService.searchWithMethod("升大四的學生可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(new RetrievedFaq(faq, 1.0d)), "Hybrid"));
        when(promptService.buildPrompt(question, List.of(new RetrievedFaq(faq, 1.0d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("不可以等到明年申請。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                new FaqRelevanceGate(),
                queryRewriteService,
                promptService,
                ollamaService,
                restTemplate,
                "http://intent-service:8001",
                true,
                12
        );

        var response = chatService.chat(question, "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("不可以等到明年申請。");
        assertThat(response.reply()).doesNotContain("休學");
    }
    @Test
    void shouldRefuseOffTopicQuestionBeforeCallingModel() {
        FaqEntry faq = new FaqEntry("Q1", "彈性學制辦公室",
                "升大四的學生可以申請校學士嗎？", "不可以。",
                List.of("校學士", "申請"), List.of());
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", true, 12);

        var response = service.chat("請問明天天氣如何？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
        assertThat(response.sources()).isEmpty();
        assertThat(response.retrievalMethod()).isEqualTo("NoEvidence");
        verify(hybridRetrievalService, never()).searchWithMethod(anyString(), anyList(), anyInt());
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldHoldConflictingDoubleMajorPolicyForHumanReview() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", true, 12);

        var response = service.chat("我有雙主修資格，可以同時申請校學士嗎？", "彈性學制辦公室");

        assertThat(response.reply()).contains("人工確認");
        assertThat(response.sources()).isEmpty();
        assertThat(response.retrievalMethod()).isEqualTo("ManualReview");
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldRejectUnknownSourceWithoutCallingModel() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat("校學士如何申請？", "unknown-office");

        assertThat(response.retrievalMethod()).isEqualTo("UnknownSource");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldRefuseEmptyRetrievalWithoutCallingModel() {
        FaqEntry faq = new FaqEntry("Q0", "彈性學制辦公室",
                "大三可以申請校學士嗎？", "可以。",
                List.of("校學士", "大三"), List.of());
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod("大三可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(), "BM25"));
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat("大三可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
        assertThat(response.retrievalMethod()).isEqualTo("NoMatch");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }


    @Test
    void shouldCiteOnlyFaqsSuppliedToAnswerPrompt() {
        FaqEntry relevant = new FaqEntry("Q2", "彈性學制辦公室",
                "申請校學士需要哪些文件？", "學習計畫書。",
                List.of("申請", "校學士"), List.of());
        FaqEntry secondary = new FaqEntry("Q3", "彈性學制辦公室",
                "預約學習規劃師要去哪裡？", "請至官網預約。",
                List.of("預約", "諮詢"), List.of());
        String question = "申請校學士需要哪些文件？";
        var top = new RetrievedFaq(relevant, 0.99d);
        var other = new RetrievedFaq(secondary, 0.80d);
        when(faqRepository.findBySource("彈性學制辦公室"))
                .thenReturn(List.of(relevant, secondary));
        when(hybridRetrievalService.searchWithMethod(question, List.of(relevant, secondary), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(top, other), "Hybrid"));
        when(promptService.buildPrompt(question, List.of(top))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("需準備學習計畫書。");

        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);
        var response = service.chat(question, "彈性學制辦公室");

        assertThat(response.sources()).extracting(source -> source.id()).containsExactly("Q2");
        verify(promptService).buildPrompt(question, List.of(top));
    }

    @Test
    void shouldNotShowReferencesForModelRefusal() {
        FaqEntry faq = new FaqEntry("Q2", "彈性學制辦公室",
                "申請校學士需要哪些文件？", "學習計畫書。",
                List.of("校學士", "申請"), List.of());
        String question = "申請校學士需要哪些文件？";
        var match = new RetrievedFaq(faq, 0.8d);
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod(question, List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "BM25"));
        when(promptService.buildPrompt(question, List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("不確定，請聯絡系辦");

        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);
        var response = service.chat(question, "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
        assertThat(response.retrievalMethod()).isEqualTo("LLMRefusal");
        assertThat(response.sources()).isEmpty();
    }


    @Test
    void shouldSendMultipleBm25CandidatesWithoutUsingHybridScoreThreshold() {
        FaqEntry first = new FaqEntry("Q11", "彈性學制辦公室",
                "校學士學程怎麼更改？", "依公告申請變更。",
                List.of("校學士", "更改"), List.of());
        FaqEntry second = new FaqEntry("Q5", "彈性學制辦公室",
                "課程規劃需要審核嗎？", "須經審查。",
                List.of("課程", "規劃"), List.of());
        String question = "校學士課程規劃可以更改嗎？";
        var a = new RetrievedFaq(first, 19.0d);
        var b = new RetrievedFaq(second, 14.0d);
        when(faqRepository.findBySource("彈性學制辦公室"))
                .thenReturn(List.of(first, second));
        when(hybridRetrievalService.searchWithMethod(question, List.of(first, second), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(a, b), "BM25"));
        when(promptService.buildPrompt(question, List.of(a, b))).thenReturn("prompt");
        when(ollamaService.generate("prompt")).thenReturn("請依公告確認更改流程。");

        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);
        var response = service.chat(question, "彈性學制辦公室");

        verify(promptService).buildPrompt(question, List.of(a, b));
        assertThat(response.sources()).extracting(s -> s.id()).containsExactly("Q11", "Q5");
    }

    @Test
    void shouldHoldParaphrasedDoubleMajorApplicationQuestions() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat("雙學士與雙主修可以一起念嗎？", "彈性學制辦公室");

        assertThat(response.retrievalMethod()).isEqualTo("ManualReview");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldRejectNullBlankControlOnlyAndOversizedMessages() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        for (String invalid : new String[]{null, "", "   ", "\u0007\u0001", "\n\t"}) {
            var response = service.chat(invalid, "彈性學制辦公室");
            assertThat(response.retrievalMethod()).isEqualTo("InvalidInput");
            assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
            assertThat(response.sources()).isEmpty();
        }

        var tooLong = service.chat("校".repeat(501), "彈性學制辦公室");
        assertThat(tooLong.retrievalMethod()).isEqualTo("InvalidInput");
        assertThat(tooLong.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
        verify(hybridRetrievalService, never()).searchWithMethod(anyString(), anyList(), anyInt());
    }

    @Test
    void shouldNormalizeControlCharactersAndWhitespaceBeforeRetrievalAndPrompt() {
        FaqEntry faq = new FaqEntry("Q2", "彈性學制辦公室",
                "申請校學士需要哪些文件？", "學習計畫書。",
                List.of("校學士", "申請"), List.of());
        var match = new RetrievedFaq(faq, 0.9d);
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod("校學士 申請", List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "Hybrid"));
        when(promptService.buildPrompt("校學士 申請", List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("需準備學習計畫書。");
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat("  校學士\u0007\t申請  ", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("需準備學習計畫書。");
        assertThat(response.retrievalMethod()).isEqualTo("Hybrid");
        verify(promptService).buildPrompt("校學士 申請", List.of(match));
    }

    @Test
    void shouldDegradeHonestlyWhenLlmFails() {
        FaqEntry faq = new FaqEntry("Q2", "彈性學制辦公室",
                "申請校學士需要哪些文件？", "學習計畫書。",
                List.of("校學士", "申請"), List.of());
        String question = "申請校學士需要哪些文件？";
        var match = new RetrievedFaq(faq, 0.9d);
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod(question, List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "Hybrid"));
        when(promptService.buildPrompt(question, List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenThrow(new IllegalStateException("ollama down"));
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat(question, "彈性學制辦公室");

        assertThat(response.retrievalMethod()).isEqualTo("LLMUnavailable");
        assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
        assertThat(response.sources()).isEmpty();
    }

    @Test
    void shouldFilterUnsafeCitationLinksAndBlankLabels() {
        FaqEntry faq = new FaqEntry("Q2", "彈性學制辦公室",
                "申請校學士需要哪些文件？", "學習計畫書。",
                List.of("校學士", "申請"),
                List.of(
                        new Link("危險", "javascript:alert(1)"),
                        new Link("換行", "java\nscript:alert(1)"),
                        new Link("", " https://example.edu/guide "),
                        new Link("合格", "https://example.edu/faq")
                ));
        String question = "申請校學士需要哪些文件？";
        var match = new RetrievedFaq(faq, 0.9d);
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.searchWithMethod(question, List.of(faq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "Hybrid"));
        when(promptService.buildPrompt(question, List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("需準備學習計畫書。");
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat(question, "彈性學制辦公室");

        assertThat(response.sources()).hasSize(1);
        assertThat(response.sources().getFirst().links())
                .extracting(Link::url)
                .containsExactly("https://example.edu/guide", "https://example.edu/faq");
        assertThat(response.sources().getFirst().links().getFirst().label()).isEqualTo("相關連結");
    }

    @Test
    void shouldHoldPolicyReviewWhenSimplifiedOrFormatCharactersObfuscateQuestion() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        for (String question : List.of(
                "雙\u200B主修和校學士可以一起申請嗎？",
                "雙\u202E主修和校學士可以一起申請嗎？",
                "双主修和校学士可以一起申请吗？")) {
            var response = service.chat(question, "彈性學制辦公室");

            assertThat(response.retrievalMethod()).isEqualTo("ManualReview");
            assertThat(response.sources()).isEmpty();
        }
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldRejectFormatOnlyMessageAsInvalidInput() {
        ChatService service = new ChatService(faqRepository, hybridRetrievalService,
                new FaqRelevanceGate(), queryRewriteService, promptService,
                ollamaService, null, "", false, 12);

        var response = service.chat("\u200B\uFEFF", "彈性學制辦公室");

        assertThat(response.retrievalMethod()).isEqualTo("InvalidInput");
        assertThat(response.sources()).isEmpty();
    }

}
