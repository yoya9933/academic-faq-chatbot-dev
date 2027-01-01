package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceHistoryTest {

    @Mock
    private FaqRepository faqRepository;

    @Mock
    private HybridRetrievalService hybridRetrievalService;

    @Mock
    private PromptService promptService;

    @Mock
    private OllamaService ollamaService;

    private final QueryRewriteService queryRewriteService =
            new QueryRewriteService(new PromptService(), org.mockito.Mockito.mock(OllamaService.class));

    private final FaqEntry leaveFaq = new FaqEntry(
            "REG-Q12",
            "註冊組",
            "休學應如何申請？",
            "填寫申請表並送交註冊組。",
            List.of("休學", "申請"),
            List.of()
    );

    private ChatService chatService() {
        return new ChatService(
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
    }

    @Test
    void shouldResolveFollowUpFromHistoryBeforeRetrieval() {
        String resolved = "那可以嗎？ 休學應如何申請？";
        RetrievedFaq match = new RetrievedFaq(leaveFaq, 1.0d);
        when(faqRepository.findBySource("註冊組")).thenReturn(List.of(leaveFaq));
        when(hybridRetrievalService.searchWithMethod(resolved, List.of(leaveFaq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "BM25"));
        when(promptService.buildPrompt(resolved, List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("可以，請填寫申請表。");

        var response = chatService().chat("那可以嗎？", "註冊組", List.of("休學應如何申請？"));

        assertThat(response.reply()).isEqualTo("可以，請填寫申請表。");
        assertThat(response.sources()).extracting(source -> source.id()).containsExactly("REG-Q12");
        verify(hybridRetrievalService).searchWithMethod(resolved, List.of(leaveFaq), 5);
        verify(promptService).buildPrompt(resolved, List.of(match));
    }

    @Test
    void shouldRejectInventedNumberInResolvedFollowUpWithoutCallingModel() {
        when(faqRepository.findBySource("註冊組")).thenReturn(List.of(leaveFaq));

        var response = chatService().chat("那要 500 元嗎？", "註冊組", List.of("休學應如何申請？"));

        assertThat(response.retrievalMethod()).isEqualTo("UnverifiedClaim");
        assertThat(response.reply()).contains("請勿採信");
        assertThat(response.sources()).isEmpty();
        verify(hybridRetrievalService, never()).searchWithMethod(anyString(), anyList(), org.mockito.ArgumentMatchers.anyInt());
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldHoldPolicyReviewWhenFollowUpResolvesToConflictingPolicy() {
        var response = chatService().chat(
                "那可以嗎？",
                "彈性學制辦公室",
                List.of("雙主修和校學士可以一起申請嗎？")
        );

        assertThat(response.retrievalMethod()).isEqualTo("ManualReview");
        assertThat(response.reply()).contains("人工確認");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldRejectOffTopicFollowUpWithoutCallingModel() {
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(List.of(
                new FaqEntry("Q1", "彈性學制辦公室", "校學士如何申請？", "依公告申請。",
                        List.of("校學士"), List.of())
        ));

        var response = chatService().chat(
                "那明天會下雨嗎？",
                "彈性學制辦公室",
                List.of("校學士如何申請？")
        );

        assertThat(response.retrievalMethod()).isEqualTo("NoEvidence");
        assertThat(response.reply()).isEqualTo("不確定，請聯絡系辦");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldIgnoreNullHistoryEntriesAndKeepPlainRequestBehavior() {
        RetrievedFaq match = new RetrievedFaq(leaveFaq, 1.0d);
        when(faqRepository.findBySource("註冊組")).thenReturn(List.of(leaveFaq));
        when(hybridRetrievalService.searchWithMethod("休學要怎麼申請？", List.of(leaveFaq), 5))
                .thenReturn(new HybridRetrievalService.SearchResult(List.of(match), "BM25"));
        when(promptService.buildPrompt("休學要怎麼申請？", List.of(match))).thenReturn("answer-prompt");
        when(ollamaService.generate("answer-prompt")).thenReturn("請填寫申請表。");

        var response = chatService().chat(
                "休學要怎麼申請？",
                "註冊組",
                Arrays.asList(null, "   ", null)
        );

        assertThat(response.reply()).isEqualTo("請填寫申請表。");
        assertThat(response.sources()).extracting(source -> source.id()).containsExactly("REG-Q12");
    }
}
