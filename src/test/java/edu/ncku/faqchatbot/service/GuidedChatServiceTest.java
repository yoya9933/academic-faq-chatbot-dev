package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.Link;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GuidedChatServiceTest {

    private static final Clock TODAY = Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC);
    private static final List<Link> LINKED = List.of(new Link("公告", "https://example.com/"));

    // Shares its wording with the question, so the answer check lets it through.
    private static final String MODEL_REPLY = "轉系於每年辦理。";

    private final OllamaService ollamaService = mock(OllamaService.class);

    @Test
    void shouldSayWhenTheDeadlineIsNotOnFile() {
        assertThat(ask("轉系什麼時候截止？", "請參考行事曆。", LINKED)).contains("查不到確切日期");
    }

    @Test
    void shouldSayWhenTheDeadlineHasPassed() {
        assertThat(ask("轉系什麼時候截止？", "受理至115年3月27日。", LINKED)).contains("115年3月27日", "已經過了");
    }

    @Test
    void shouldSayWhenTheDateHasNoYear() {
        assertThat(ask("轉系什麼時候截止？", "至1月20日止。", LINKED)).contains("沒有標明年度");
    }

    @Test
    void shouldAddNothingWhenTheDeadlineIsStillAhead() {
        assertThat(ask("轉系什麼時候截止？", "受理至116年3月27日。", LINKED)).isEqualTo(MODEL_REPLY);
    }

    @Test
    void shouldIgnoreDatesThatAreNotDeadlines() {
        assertThat(ask("轉系什麼時候截止？", "至1月20日止；費用標準已於108年12月11日教務會議修正通過。", LINKED))
                .contains("沒有標明年度").doesNotContain("已經過了");
        assertThat(ask("轉系什麼時候截止？", "請看公告；最後更新日期 : 2026-03-10", LINKED)).contains("查不到確切日期");
    }

    @Test
    void shouldJudgeTheDateInTheReplyWhenItCitesALowerRankedRecord() {
        FaqEntry form = new FaqEntry("REG-Q5", "註冊組", "轉系表單", "請參考表單。", List.of("轉系"), LINKED);
        FaqEntry period = new FaqEntry("REG-Q6", "註冊組", "轉系登記期間", "5月29日至6月3日。", List.of("轉系"), LINKED);
        GuidedChatService service = service(form, period);
        when(ollamaService.generate(any())).thenReturn("登記期間為 5 月 29 日至 6 月 3 日。");

        assertThat(service.chat("轉系什麼時候截止？", "註冊組").reply())
                .contains("沒有標明年度").doesNotContain("查不到確切日期");
    }

    @Test
    void shouldAddNothingToOtherQuestions() {
        assertThat(ask("轉系要準備哪些資料？", "請參考行事曆。", LINKED)).isEqualTo(MODEL_REPLY);
    }

    @Test
    void shouldSayWhenTheRecordHasNoOfficialLink() {
        assertThat(ask("轉系要準備哪些資料？", "成績單。", null)).contains("沒有附官方連結");
    }

    @Test
    void shouldSayTheFeeIsNotOnFileInsteadOfLettingTheModelGuess() {
        assertThat(ask("轉系要繳費嗎？", "請準備成績單。", LINKED))
                .startsWith("資料中沒有提到費用。").contains("50120").contains("請準備成績單。");
        assertThat(ask("轉系要繳費嗎？", "每份 20 元。", LINKED)).isEqualTo(MODEL_REPLY);
        assertThat(ask("轉系要繳費嗎？", "免費。", LINKED)).isEqualTo(MODEL_REPLY);
        assertThat(ask("轉系要準備哪些資料？", "請準備成績單。", LINKED)).isEqualTo(MODEL_REPLY);
    }

    @Test
    void shouldSayTheTimeIsNotOnFileInsteadOfLettingTheModelGuess() {
        FaqEntry review = new FaqEntry("Q28", "註冊組", "完成諮詢後一定會錄取轉系嗎？", "仍需通過審查。", List.of("轉系"), LINKED);

        assertThat(service(review).chat("轉系審查結果什麼時候公布？", "註冊組").reply()).startsWith("資料中沒有提到時間。");
    }

    @Test
    void shouldShowTheOfficialTextWhenTheModelIsSilentOrAddsSomething() {
        GuidedChatService service = service("成績單 1 份。", LINKED);
        when(ollamaService.generate(any())).thenReturn(ScenarioOllamaService.NO_MODEL_ANSWER);
        assertThat(service.chat("轉系要準備哪些資料？", "註冊組").reply()).isEqualTo("成績單 1 份。");
        when(ollamaService.generate(any())).thenReturn("轉系要準備成績單 3 份。");
        assertThat(service.chat("轉系要準備哪些資料？", "註冊組").reply()).isEqualTo("成績單 1 份。");
    }

    @Test
    void shouldPassOnThatTheRecordsAreOnlyTheClosestOnes() {
        GuidedChatService service = service("成績單。", LINKED);
        when(ollamaService.generate(any())).thenReturn(ScenarioPromptService.UNSURE + "以下是最接近的官方資料：成績單。");

        assertThat(service.chat("轉系要準備哪些資料？", "註冊組").reply()).startsWith("不確定這是不是你要問的。");
    }

    @Test
    void shouldTellTheStudentWhomToAskWhenNothingIsFound() {
        ChatResponse response = service("成績單。", LINKED).chat("我的貓打噴嚏", "註冊組");

        assertThat(response.reply()).contains("註冊組").contains("50120");
        assertThat(response.sources()).isEmpty();
    }

    @Test
    void shouldRefuseInsteadOfFailingWhenTheOfficeIsMissingOrUnknown() {
        GuidedChatService service = service("成績單。", LINKED);

        assertThat(service.chat("轉系要準備哪些資料？", null).sources()).isEmpty();
        assertThat(service.chat("轉系要準備哪些資料？", "不存在的處室").sources()).isEmpty();
    }

    @Test
    void shouldApplyTheRoutingRulesEvenWhenTheOfficeWasPickedByHand() {
        GuidedChatService service = service("成績單。", LINKED);

        assertThat(service.chat("今天股市會漲嗎？", "註冊組").retrievalMethod()).isEqualTo("OutOfScope");
        assertThat(service.chat("申請截止日期是什麼時候？", "註冊組").reply()).contains("轉系").doesNotContain("暑修");
        assertThat(service.chat("申請截止日期是什麼時候？", "彈性學制辦公室").retrievalMethod()).isNotEqualTo("NeedsTopic");
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldWarnAboutExpiredRecordsWhateverTheQuestionAsks() {
        FaqEntry exchange = new FaqEntry("CID-019.2", "課務組", "國內交換生名額", "每校10名。", List.of("國內交換生"), LINKED);
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findBySource("課務組")).thenReturn(List.of(exchange));
        when(ollamaService.generate(any())).thenReturn("國內交換生每校10名。");
        GuidedChatService service = service(repository, new ScenarioRetrieval(new BM25Service(),
                mock(EmbeddingRetrievalService.class), DepartmentRouterTest.campusRules()));

        assertThat(service.chat("國內交換生有幾個名額？", "課務組").reply()).contains("115年3月27日", "已經過期");
    }

    @Test
    void shouldRemindStudentsAboutLeaveLimitsWithoutAskingAModel() {
        assertThat(ask("轉系後可以延長休學嗎？", "可以。", LINKED)).contains("累計休學年限");
    }

    @Test
    void shouldSearchOnlyThePickedTopic() {
        FaqEntry transfer = new FaqEntry("REG-Q5", "註冊組", "轉系於每年何時辦理？", "請參考行事曆。", List.of("轉系"), LINKED);
        FaqEntry refund = new FaqEntry("REG-Q16", "註冊組", "休退學可以退費嗎？", "退費申請截止日期請參考行事曆。",
                List.of("退費", "申請截止日期"), LINKED);
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findBySource("註冊組")).thenReturn(List.of(refund, transfer));
        when(ollamaService.generate(any())).thenReturn(MODEL_REPLY);
        EmbeddingRetrievalService noEmbedding = mock(EmbeddingRetrievalService.class);
        GuidedChatService service = service(repository, new ScenarioRetrieval(new BM25Service(), noEmbedding,
                DepartmentRouterTest.campusRules()));

        assertThat(service.chat("轉系：申請截止日期是什麼時候？", "註冊組").sources())
                .extracting(source -> source.id()).containsExactly("REG-Q5");
    }

    @Test
    void shouldHoldPolicyQuestionsWhicheverOfficeIsPicked() {
        ChatResponse response = service("成績單。", LINKED).chat("我有雙主修資格，可以同時申請校學士嗎？", "註冊組");

        assertThat(response.retrievalMethod()).isEqualTo("ManualReview");
        assertThat(response.reply()).contains("人工確認");
        assertThat(response.sources()).isEmpty();
        verify(ollamaService, never()).generate(anyString());
    }

    private String ask(String question, String faqAnswer, List<Link> links) {
        return service(faqAnswer, links).chat(question, "註冊組").reply();
    }

    private GuidedChatService service(String faqAnswer, List<Link> links) {
        return service(new FaqEntry("REG-Q5", "註冊組", "轉系於每年何時辦理？", faqAnswer, List.of("轉系"), links));
    }

    private GuidedChatService service(FaqEntry... faqs) {
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findBySource("註冊組")).thenReturn(List.of(faqs));
        HybridRetrievalService retrieval = mock(HybridRetrievalService.class);
        when(retrieval.searchWithMethod(anyString(), any(), anyInt())).thenReturn(
                new HybridRetrievalService.SearchResult(
                        Arrays.stream(faqs).map(faq -> new RetrievedFaq(faq, 9.0d)).toList(), "BM25"));
        when(ollamaService.generate(any())).thenReturn(MODEL_REPLY);
        return service(repository, retrieval);
    }

    private GuidedChatService service(FaqRepository repository, HybridRetrievalService retrieval) {
        return new GuidedChatService(repository, retrieval, new FaqRelevanceGate(), mock(PromptService.class), ollamaService,
                DepartmentRouterTest.campusRules(), Scenario.load(new ObjectMapper(), "campus"), TODAY);
    }
}
