package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.model.RouteResponse.Candidate;
import edu.ncku.faqchatbot.model.RouteResponse.Decision;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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

    private static DepartmentRouter router() {
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findAll()).thenReturn(FAQS);
        when(repository.findBySource(anyString())).thenAnswer(call ->
                FAQS.stream().filter(faq -> faq.source().equals(call.getArgument(0))).toList());
        return new DepartmentRouter(repository, new BM25Service(), new FaqRelevanceGate());
    }

    private static FaqEntry faq(String id, String source, String question, List<String> keywords) {
        return new FaqEntry(id, source, question, "請依公告辦理。", keywords, List.of());
    }

    private static List<String> sources(RouteResponse response) {
        return response.candidates().stream().map(Candidate::source).toList();
    }
}
