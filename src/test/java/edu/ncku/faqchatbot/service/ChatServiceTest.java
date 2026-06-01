package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.IntentResponse;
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
        when(hybridRetrievalService.isHybridAvailable()).thenReturn(false);
        when(hybridRetrievalService.search("升大四的學生可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(List.of(new RetrievedFaq(faq, 1.5d)));
        when(promptService.buildPrompt("我今年大三，我明年能申請校學士嗎？", List.of(new RetrievedFaq(faq, 1.5d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("不可以。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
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
        verify(hybridRetrievalService).search("升大四的學生可以申請校學士嗎？", List.of(faq), 5);
        verify(promptService).buildPrompt("我今年大三，我明年能申請校學士嗎？", List.of(new RetrievedFaq(faq, 1.5d)));
    }

    @Test
    void shouldSkipRewriteWhenFlagDisabled() {
        FaqEntry faq = new FaqEntry(
                "Q4",
                "彈性學制辦公室",
                "已具備雙主修身份可以申請校學士嗎？",
                "可以申請。",
                List.of("雙主修", "申請"),
                List.of()
        );

        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(faq));
        when(hybridRetrievalService.isHybridAvailable()).thenReturn(true);
        when(hybridRetrievalService.search("已具備雙主修身份可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(List.of(new RetrievedFaq(faq, 1.2d)));
        when(promptService.buildPrompt("已具備雙主修身份可以申請校學士嗎？", List.of(new RetrievedFaq(faq, 1.2d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("可以申請。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                queryRewriteService,
                promptService,
                ollamaService,
                null,
                "",
                false,
                12
        );

        var response = chatService.chat("已具備雙主修身份可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(response.reply()).isEqualTo("可以申請。");
        assertThat(response.retrievalMethod()).isEqualTo("Hybrid");
        verify(queryRewriteService, never()).rewrite(anyString(), anyString());
        verify(hybridRetrievalService).search("已具備雙主修身份可以申請校學士嗎？", List.of(faq), 5);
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
        when(hybridRetrievalService.isHybridAvailable()).thenReturn(true);
        when(hybridRetrievalService.search("校學士？", List.of(faq), 5))
                .thenReturn(List.of(new RetrievedFaq(faq, 1.0d)));
        when(promptService.buildPrompt("校學士？", List.of(new RetrievedFaq(faq, 1.0d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("校學士是彈性跨域學習制度。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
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
        verify(hybridRetrievalService).search("校學士？", List.of(faq), 5);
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
        when(hybridRetrievalService.isHybridAvailable()).thenReturn(true);
        when(hybridRetrievalService.search("升大四的學生可以申請校學士嗎？", List.of(faq), 5))
                .thenReturn(List.of(new RetrievedFaq(faq, 1.0d)));
        when(promptService.buildPrompt(question, List.of(new RetrievedFaq(faq, 1.0d))))
                .thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("不可以等到明年申請。");

        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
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
}
