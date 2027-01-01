package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FaqRelevanceGateTest {

    private final FaqRelevanceGate gate = new FaqRelevanceGate();

    @Test
    void acceptsDomainSpecificQuestions() {
        FaqEntry schoolBachelor = new FaqEntry("Q0", "彈性學制辦公室",
                "大一、大二、大三學生可以申請校學士嗎？", "可以。",
                List.of("校學士", "大三"), List.of());
        FaqEntry leave = new FaqEntry("REG-Q12", "註冊組",
                "休學應如何申請？", "填寫申請表。",
                List.of("休學", "申請"), List.of());

        assertThat(gate.hasEvidence("大三能申請校學士嗎？", List.of(schoolBachelor))).isTrue();
        assertThat(gate.hasEvidence("我要休學", List.of(leave))).isTrue();
    }

    @Test
    void rejectsUnrelatedOrEmptyQuestions() {
        FaqEntry faq = new FaqEntry("Q31", "彈性學制辦公室",
                "要去哪裡預約學習規劃師諮詢面談？", "請至官網預約。",
                List.of("預約", "諮詢"), List.of());

        assertThat(gate.hasEvidence("明天會下雨嗎？", List.of(faq))).isFalse();
        assertThat(gate.hasEvidence("我要買手機要去哪裡？", List.of(faq))).isFalse();
        assertThat(gate.hasEvidence("", List.of(faq))).isFalse();
        assertThat(gate.hasEvidence("校學士", List.of())).isFalse();
    }

    @Test
    void rejectsGenericApplyQuestionWithoutTopic() {
        FaqEntry faq = new FaqEntry("Q1", "註冊組",
                "休學應如何申請？", "填寫申請表。", List.of("休學", "申請"), List.of());

        assertThat(gate.hasEvidence("請問如何申請", List.of(faq))).isFalse();
        assertThat(gate.hasEvidence("我想申請", List.of(faq))).isFalse();
        assertThat(gate.hasEvidence("???", List.of(faq))).isFalse();
    }

    @Test
    void handlesNullFieldsAndMixedLanguageQueriesWithoutThrowing() {
        FaqEntry faqWithNulls = new FaqEntry("Q1", "彈性學制辦公室", null, null, null, null);
        FaqEntry gpaFaq = new FaqEntry("Q2", "彈性學制辦公室",
                "校學士會看 GPA 嗎？", "會參考。", List.of("GPA", "校學士"), List.of());

        assertThat(gate.hasEvidence("校學士 GPA 標準?", List.of(faqWithNulls, gpaFaq))).isTrue();
        assertThat(gate.hasEvidence(null, List.of(gpaFaq))).isFalse();
        assertThat(gate.hasEvidence("   ", List.of(gpaFaq))).isFalse();
        assertThat(gate.hasEvidence("校學士", null)).isFalse();
        assertThat(gate.hasEvidence("校學士", java.util.Arrays.asList((FaqEntry) null))).isFalse();
    }

    @Test
    void acceptsSimplifiedChineseDomainTerms() {
        FaqEntry faq = new FaqEntry("Q19", "彈性學制辦公室",
                "雙學士是否等同於雙主修？", "不同。",
                List.of("雙主修", "雙學士"), List.of());

        assertThat(gate.hasEvidence("双主修和双学士一样吗？", List.of(faq))).isTrue();
        assertThat(gate.hasEvidence("双主修是什么？", List.of(faq))).isTrue();
    }
}
