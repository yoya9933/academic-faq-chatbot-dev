package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScenarioRetrievalTest {

    private final FaqEntry apply = faq("REG-Q5", "轉系於每年何時辦理？", "轉系");
    private final FaqEntry number = faq("REG-Q6", "轉系後學號會改嗎？", "轉系");
    private final FaqEntry refund = faq("REG-Q16", "休退學可以退費嗎？", "申請截止日期");
    private final FaqEntry card = faq("REG-Q7", "證件遺失如何補發？", "補發");
    private final List<FaqEntry> office = List.of(apply, number, refund, card);

    private final EmbeddingRetrievalService embedding = mock(EmbeddingRetrievalService.class);
    private final ScenarioRetrieval retrieval =
            new ScenarioRetrieval(new BM25Service(), embedding, DepartmentRouterTest.campusRules());

    @Test
    void shouldLetMeaningOutrankAKeywordMatch() {
        cosines(0.40, 0.42, 0.45, 0.70);

        // Only the refund record shares words with the question.
        assertThat(ids("卡片掉了，申請截止日期？")).startsWith("REG-Q7");
    }

    @Test
    void shouldGiveOneRecordOnlyWhenItIsFarAhead() {
        cosines(0.70, 0.45, 0.40, 0.40);
        assertThat(ids("轉系何時辦理？")).containsExactly("REG-Q5");
    }

    @Test
    void shouldNotTrustMeaningAloneWithASingleRecord() {
        cosines(0.40, 0.40, 0.40, 0.90);
        // Meaning puts REG-Q7 far ahead, but the keywords point to REG-Q16.
        assertThat(ids("卡片掉了，申請截止日期？")).startsWith("REG-Q7").hasSize(3);
    }

    @Test
    void shouldGiveThreeRecordsBelowTheSingleRecordCutoffOnACloseCall() {
        cosines(0.70, 0.69, 0.68, 0.40);

        List<RetrievedFaq> matches = retrieval.searchWithMethod("轉系", office, 5).matches();
        assertThat(matches).hasSize(3);
        assertThat(matches).allMatch(match -> match.score() < 0.98d);
    }

    @Test
    void shouldKeepBothRecordsOfAPickedTopicWhenTheyAreEquallyClose() {
        // Compared with each other only, 0.70 would be "closest" and 0.68 "farthest": a false clear lead.
        cosines(0.70, 0.68, 0.45, 0.40);
        assertThat(ids("轉系：要怎麼辦？")).containsExactlyInAnyOrder("REG-Q5", "REG-Q6");
    }

    @Test
    void shouldGiveEveryRecordOfATinyOffice() {
        cosines(0.70, 0.45, 0.40);
        assertThat(retrieval.searchWithMethod("轉系何時辦理？", office.subList(0, 3), 5).matches()).hasSize(3);
    }

    @Test
    void shouldSearchOnlyThePickedTopicEvenWithoutEmbeddings() {
        var result = retrieval.searchWithMethod("轉系：申請截止日期是什麼時候？", office, 5);

        assertThat(result.method()).isEqualTo("BM25");
        assertThat(result.matches()).extracting(match -> match.faq().id()).doesNotContain("REG-Q16");
    }

    @Test
    void shouldFallBackToKeywordsWhenTheQuestionCannotBeEmbedded() {
        when(embedding.isAvailable()).thenReturn(true);
        when(embedding.search(anyString(), any(), anyInt())).thenThrow(new IllegalStateException("down"));

        var result = retrieval.searchWithMethod("轉系何時辦理？", office, 5);
        assertThat(result.method()).isEqualTo("BM25");
        assertThat(result.matches().getFirst().faq().id()).isEqualTo("REG-Q5");
    }

    private List<String> ids(String question) {
        return retrieval.searchWithMethod(question, office, 5).matches().stream().map(match -> match.faq().id()).toList();
    }

    /** One cosine per record of the office, returned the way the store does: as (cosine + 1) / 2. */
    private void cosines(double... values) {
        when(embedding.isAvailable()).thenReturn(true);
        when(embedding.search(anyString(), any(), anyInt())).thenAnswer(call -> IntStream.range(0, values.length)
                .filter(i -> call.<List<FaqEntry>>getArgument(1).contains(office.get(i)))
                .mapToObj(i -> new RetrievedFaq(office.get(i), (values[i] + 1) / 2)).toList());
    }

    private static FaqEntry faq(String id, String question, String keyword) {
        return new FaqEntry(id, "註冊組", question, "請依公告辦理。", List.of(keyword), List.of());
    }
}
