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
}
