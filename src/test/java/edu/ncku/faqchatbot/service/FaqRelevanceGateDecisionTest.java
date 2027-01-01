package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FaqRelevanceGateDecisionTest {

    private final FaqRelevanceGate gate = new FaqRelevanceGate();

    private final List<FaqEntry> faqs = List.of(
            new FaqEntry(
                    "Q1",
                    "彈性學制辦公室",
                    "大一、大二、大三學生可以申請校學士嗎？",
                    "可以，依公告提出申請。",
                    List.of("校學士", "申請", "大三"),
                    List.of()
            ),
            new FaqEntry(
                    "REG-Q12",
                    "註冊組",
                    "休學應如何申請？",
                    "填寫申請表並送交註冊組。",
                    List.of("休學", "申請"),
                    List.of()
            ),
            new FaqEntry(
                    "REG-Q13",
                    "註冊組",
                    "學期中辦理休學，該學期成績如何計算？",
                    "該學期的選課（含彈性密集課程）或成績紀錄皆取消，不列入成績計算。",
                    List.of("休學", "成績計算", "選課取消", "學期成績", "彈性密集課程"),
                    List.of()
            ),
            new FaqEntry(
                    "PE-Q1",
                    "體育室",
                    "獎勵優秀高中生就讀獎學金如何申請？",
                    "依體育室公告提出申請。",
                    List.of("獎學金", "高中生"),
                    List.of()
            ),
            new FaqEntry(
                    "CID-024",
                    "課務組",
                    "學位考試篇有哪些資訊？",
                    "遇颱風、豪雨等停班停課或考試時間衝突時，研究生得申請學位考試視訊考試。",
                    List.of("學位考試篇", "視訊考試", "颱風", "停課"),
                    List.of()
            ),
            new FaqEntry(
                    "Q2",
                    "彈性學制辦公室",
                    "申請校學士審查會考量成績嗎？申請校學士需要準備哪些文件？",
                    "沒有設定成績門檻，也沒有 GPA 限制。",
                    List.of("申請", "文件", "準備", "審查", "成績", "GPA"),
                    List.of()
            )
    );

    @Test
    void returnsAcceptForSupportedDomainQuestions() {
        assertThat(gate.evaluate("大三可以申請校學士嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
        assertThat(gate.evaluate("休學要怎麼申請？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }

    @Test
    void acceptsSupportedCancellationQuestionFromFaq() {
        assertThat(gate.evaluate("休學後，該學期的選課和成績會取消嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
        assertThat(gate.evaluate("休學後成績會取消嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }

    @Test
    void acceptsAcademicQuestionMentioningWeatherWhenFaqSupportsIt() {
        assertThat(gate.evaluate("颱風停課時，學位考試可以用視訊嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }

    @Test
    void acceptsStudentReportedNumberWhenFaqAnswersEligibility() {
        assertThat(gate.evaluate("我的 GPA 是 2.8，可以申請校學士嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }

    @Test
    void returnsNoEvidenceForOutOfScopeQuestionEvenWhenDomainTermPresent() {
        assertThat(gate.evaluate("校學士附近的牛肉湯哪家好吃？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.NO_EVIDENCE);
        assertThat(gate.evaluate("明天會下雨嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.NO_EVIDENCE);
        assertThat(gate.evaluate("那明天會下雨嗎？ 校學士如何申請？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.NO_EVIDENCE);
        assertThat(gate.evaluate("", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.NO_EVIDENCE);
    }

    @Test
    void returnsUnverifiedClaimForInventedNumber() {
        assertThat(gate.evaluate("校學士申請需要 50 學分嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("休學要繳 999 元嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
    }

    @Test
    void returnsUnverifiedClaimForRumourCueAndUnknownQuotedPhrase() {
        assertThat(gate.evaluate("聽說校學士已經取消申請門檻了", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("校學士已經取消申請門檻了", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("學校已經取消休學申請規定了", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("校學士有所謂「保證錄取」嗎？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
    }

    @Test
    void distinguishesFakeScholarshipFromKnownAndGenericScholarshipQuestions() {
        assertThat(gate.evaluate("請問台積電獎學金如何申請？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("諾貝爾獎學金怎麼申請？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.UNVERIFIED_CLAIM);
        assertThat(gate.evaluate("獎勵優秀高中生就讀獎學金怎麼申請？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
        assertThat(gate.evaluate("其他獎學金有哪些？", faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }

    @Test
    void acceptsKnownScholarshipWhenResolvedFollowUpPrependsContext() {
        String resolved = "那要怎麼申請 獎勵優秀高中生就讀獎學金";

        assertThat(gate.evaluate(resolved, faqs))
                .isEqualTo(FaqRelevanceGate.Decision.ACCEPT);
    }
}
