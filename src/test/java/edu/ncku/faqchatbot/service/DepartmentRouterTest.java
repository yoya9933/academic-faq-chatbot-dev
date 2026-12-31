package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.model.RouteResponse.Candidate;
import edu.ncku.faqchatbot.model.RouteResponse.Decision;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DepartmentRouterTest {

    private static final List<FaqEntry> FAQS = List.of(
            faq("REG-Q7", "註冊組", "學生證遺失如何申請補發？", List.of("學生證", "遺失", "補發")),
            faq("PE-003", "體育室", "沒有選上體育課，可以至體育室加簽嗎？", List.of("體育課", "加簽")),
            faq("Q26", "彈性學制辦公室", "修讀校學士學生的書卷獎評定方式會改變嗎？", List.of("書卷獎", "評定")),
            faq("ADMS-010", "綜合業務組", "優良學生書卷獎有哪些資訊？", List.of("書卷獎", "評定"))
    );

    @Test
    void shouldRouteToTheOnlyOfficeThatStandsOut() {
        RouteResponse response = router().route("學生證遺失如何補發？");

        assertThat(response.decision()).isEqualTo(Decision.AUTO);
        assertThat(sources(response)).containsExactly("註冊組");
    }

    @Test
    void shouldAskWhenOfficesScoreCloseTogether() {
        RouteResponse response = router().route("書卷獎如何評定？");

        assertThat(response.decision()).isEqualTo(Decision.ASK);
        assertThat(sources(response)).containsExactlyInAnyOrder("彈性學制辦公室", "綜合業務組");
    }

    @Test
    void shouldReturnNoneWithoutEvidence() {
        RouteResponse response = router().route("請問明天天氣如何？");

        assertThat(response.decision()).isEqualTo(Decision.NONE);
        assertThat(response.candidates()).isEmpty();
    }

    @Test
    void shouldSendHeldPolicyQuestionsToTheOfficeThatHoldsThem() {
        RouteResponse response = router().route("我有雙主修資格，可以同時申請校學士嗎？");

        assertThat(response.decision()).isEqualTo(Decision.AUTO);
        assertThat(sources(response)).containsExactly("彈性學制辦公室");
    }

    @Test
    void shouldAskForTheTopicWhenTheQuestionNamesNone() {
        RouteResponse response = router().route("申請截止日期是什麼時候？");

        assertThat(response.decision()).isEqualTo(Decision.CLARIFY);
        assertThat(response.candidates()).isEmpty();
        assertThat(response.prompt()).isEqualTo("你要申請哪一項業務？");
        assertThat(response.topics()).isNotEmpty();
    }

    @Test
    void shouldGoStraightToTheOfficeInChargeAfterATopicIsPicked() {
        assertThat(router().route("什麼時候截止？").topics()).contains("轉系").allSatisfy(topic ->
                assertThat(router().route(topic + "：什麼時候截止？").decision()).isEqualTo(Decision.AUTO));
        assertThat(sources(router().route("轉系：什麼時候截止？"))).containsExactly("註冊組");
    }

    @Test
    void shouldOfferTheOfficeInChargeWhenAnotherOfficeScoresHigher() {
        // 書卷獎 belongs to 綜合業務組, but the best match here is the 彈性學制辦公室 record.
        RouteResponse response = router().route("校內書卷獎評定方式會改變嗎？");

        assertThat(response.decision()).isEqualTo(Decision.ASK);
        assertThat(sources(response)).containsExactly("彈性學制辦公室", "綜合業務組");
    }

    @Test
    void shouldRefuseOutOfScopeUnlessAKnownTopicIsMentioned() {
        assertThat(router().route("學生證宿舍補發網路密碼是什麼？").decision()).isEqualTo(Decision.AUTO);
        assertThat(router().route("宿舍遺失補發網路密碼是什麼？").decision()).isEqualTo(Decision.NONE);
    }

    @Test
    void shouldStayInScopeWhenTheRestOfTheQuestionNamesARecord() {
        // 社團 is out of scope, 書卷獎 is not.
        assertThat(router().route("社團幹部可以領書卷獎嗎？").decision()).isNotEqualTo(Decision.NONE);
        assertThat(router().route("社團幹部要怎麼選？").decision()).isEqualTo(Decision.NONE);
    }

    @Test
    void shouldKeepAHandPickedOfficeAndAskOnlyForItsOwnTopics() {
        assertThat(sources(router().route("註冊組：在學證明怎麼申請？"))).containsExactly("註冊組");

        RouteResponse vague = router().route("註冊組：申請截止日期是什麼時候？");
        assertThat(vague.decision()).isEqualTo(Decision.CLARIFY);
        assertThat(vague.topics()).contains("轉系").doesNotContain("暑修");
        // One topic only, so there is nothing to ask.
        assertThat(router().route("彈性學制辦公室：申請截止日期是什麼時候？").decision()).isEqualTo(Decision.AUTO);
    }

    @Test
    void shouldNotChooseAnOfficeByMeaningAlone() {
        EmbeddingRetrievalService closeToEverything = mock(EmbeddingRetrievalService.class);
        when(closeToEverything.isAvailable()).thenReturn(true);
        when(closeToEverything.search(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RetrievedFaq(FAQS.getFirst(), 1.0d)));

        // Shares only the single character 轉 with a record. The student may choose it; the system must not.
        RouteResponse response = router(closeToEverything).route("轉角那家麵店好吃嗎？");
        assertThat(response.decision()).isEqualTo(Decision.ASK);
        assertThat(response.candidates().getFirst().question()).isEqualTo(FAQS.getFirst().question());
        assertThat(router().route("轉角那家麵店好吃嗎？").decision()).isEqualTo(Decision.NONE);
    }

    private static DepartmentRouter router() {
        return router(mock(EmbeddingRetrievalService.class));
    }

    private static DepartmentRouter router(EmbeddingRetrievalService embedding) {
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findAll()).thenReturn(FAQS);
        when(repository.findBySource(anyString())).thenAnswer(call ->
                FAQS.stream().filter(faq -> faq.source().equals(call.getArgument(0))).toList());
        return new DepartmentRouter(repository, new BM25Service(),
                new ScenarioRelevanceGate(campusRules(), embedding), campusRules());
    }

    static QuestionRules campusRules() {
        ObjectMapper objectMapper = new ObjectMapper();
        return new QuestionRules(Scenario.load(objectMapper, "campus"),
                Scenario.read(objectMapper, "scenarios/wording.json", Scenario.Wording.class));
    }

    private static FaqEntry faq(String id, String source, String question, List<String> keywords) {
        return new FaqEntry(id, source, question, "請依公告辦理。", keywords, List.of());
    }

    private static List<String> sources(RouteResponse response) {
        return response.candidates().stream().map(Candidate::source).toList();
    }
}
