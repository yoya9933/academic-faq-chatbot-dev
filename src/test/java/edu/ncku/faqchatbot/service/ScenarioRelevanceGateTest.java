package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScenarioRelevanceGateTest {

    private static final String QUESTION = "教室要怎麼借用？";
    private final List<FaqEntry> faqs = List.of(
            new FaqEntry("CID-020", "課務組", "場地租借資訊", "請至系統登記。", List.of("場地"), List.of()));
    private final EmbeddingRetrievalService embedding = mock(EmbeddingRetrievalService.class);
    private final ScenarioRelevanceGate gate = new ScenarioRelevanceGate(DepartmentRouterTest.campusRules(), embedding);

    @Test
    void shouldAcceptDifferentWordingWithACloseMeaning() {
        cosine(0.63);
        assertThat(gate.hasEvidence(QUESTION, faqs)).isTrue();
        cosine(0.61);
        assertThat(gate.hasEvidence(QUESTION, faqs)).isFalse();
    }

    @Test
    void shouldAcceptOneSpecificKeywordButNotGeneralWording() {
        List<FaqEntry> records = List.of(new FaqEntry("ADMS-018", "綜合業務組", "僑生文件", "請見公告。", List.of("僑生", "文件"), List.of()));

        assertThat(gate.suggestions("僑生怎麼來？", records)).isEqualTo(records);
        assertThat(gate.suggestions("文件在哪？", records)).isEmpty();
        // A single word is a hint, not enough to answer.
        assertThat(gate.sharesWording("僑生怎麼來？", records)).isFalse();
    }

    @Test
    void shouldNotTakeASynonymForTheSubject() {
        // 球拍 was added to the keywords as a synonym; the record itself is about something else.
        List<FaqEntry> records = List.of(new FaqEntry("PE-1", "體育室", "體育器材", "請填表。", List.of("器材", "球拍"), List.of()));

        assertThat(gate.suggestions("球拍推薦哪支？", records)).isEmpty();
    }

    @Test
    void shouldNotTakeSharedFunctionWordsForEvidence() {
        List<FaqEntry> records = List.of(new FaqEntry("REG-Q7", "註冊組", "證件掉了要如何補辦？", "請至櫃台。", List.of(), List.of()));

        assertThat(gate.sharesWording("手機掉了要去哪裡找？", records)).isFalse();
        assertThat(gate.suggestions("手機掉了要去哪裡找？", records)).isEqualTo(records);
    }

    @Test
    void shouldNotLetMeaningAffectTheChoiceOfOffice() {
        cosine(0.99);
        assertThat(gate.sharesWording(QUESTION, faqs)).isFalse();
    }

    @Test
    void shouldCheckWordingOnlyWhenEmbeddingsFail() {
        assertThat(gate.hasEvidence(QUESTION, faqs)).isFalse();

        when(embedding.isAvailable()).thenReturn(true);
        when(embedding.search(anyString(), any(), anyInt())).thenThrow(new IllegalStateException("down"));
        assertThat(gate.hasEvidence(QUESTION, faqs)).isFalse();
        assertThat(gate.hasEvidence("場地租借怎麼辦？", faqs)).isTrue();
    }

    private void cosine(double value) {
        when(embedding.isAvailable()).thenReturn(true);
        when(embedding.search(anyString(), any(), anyInt()))
                .thenReturn(List.of(new RetrievedFaq(faqs.getFirst(), (value + 1) / 2)));
    }
}
