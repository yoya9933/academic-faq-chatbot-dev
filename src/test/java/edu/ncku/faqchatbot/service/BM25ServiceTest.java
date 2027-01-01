package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BM25ServiceTest {

    private final BM25Service bm25Service = new BM25Service();

    @Test
    void shouldFindRelevantFaqs() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q1", "彈性學制辦公室", "升大四可以申請嗎", "不可以", List.of("大四", "申請"), List.of()),
                new FaqEntry("Q2", "彈性學制辦公室", "可以申請其他獎學金嗎", "可以", List.of("獎學金"), List.of())
        );

        var results = bm25Service.search("大四可以申請嗎", faqs, 3);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("Q1");
    }

    @Test
    void shouldPreferInitialLeaveApplicationOverContinuedLeaveForGeneralLeaveQuery() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry(
                        "REG-Q12",
                        "註冊組",
                        "休學應如何申請？條件為何？",
                        "辦理時間為每學期開始至學期考試前。申請流程：至表件系統線上填寫申請表，持申請表至各單位辦理後交回註冊組。",
                        List.of("休學", "辦理休學", "休學手續", "初次休學", "申請條件"),
                        List.of()
                ),
                new FaqEntry(
                        "REG-Q14",
                        "註冊組",
                        "目前休學中，如何辦理繼續休學？",
                        "最遲於該次休學期滿前，再填一次休學申請表。因前次休學已辦理離校手續，不需重新辦理。",
                        List.of("繼續休學", "休學期滿", "申請表"),
                        List.of()
                )
        );

        var results = bm25Service.search("如何辦理休學手續？", faqs, 2);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("REG-Q12");
    }

    @Test
    void shouldReturnEmptyForNullBlankOrInvalidRequests() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q1", "註冊組", "如何申請休學？", "填寫申請表。", List.of("休學"), List.of())
        );

        assertThat(bm25Service.search(null, faqs, 5)).isEmpty();
        assertThat(bm25Service.search("   ", faqs, 5)).isEmpty();
        assertThat(bm25Service.search("\u0000\u0007", faqs, 5)).isEmpty();
        assertThat(bm25Service.search("休學", null, 5)).isEmpty();
        assertThat(bm25Service.search("休學", List.of(), 5)).isEmpty();
        assertThat(bm25Service.search("休學", faqs, 0)).isEmpty();
        assertThat(bm25Service.search("休學", java.util.Arrays.asList((FaqEntry) null), 5)).isEmpty();
    }

    @Test
    void shouldTolerateMissingFieldsAndMixedCaseEnglishTokens() {
        List<FaqEntry> faqs = java.util.Arrays.asList(
                null,
                new FaqEntry("Q1", "彈性學制辦公室", "校學士會看 GPA 嗎？", null, null, null),
                new FaqEntry("Q2", "彈性學制辦公室", "GPA 審查標準", "至少 2.0。", List.of("GPA", "審查"), List.of())
        );

        var results = bm25Service.search("gpa 審查", faqs, 5);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("Q2");
    }

    @Test
    void shouldTokenizeChineseBigramsAndLatinSeparately() {
        var tokens = bm25Service.tokenize("休學 ABC，休學");

        assertThat(tokens).contains("休", "學", "休學", "abc");
        assertThat(bm25Service.tokenize(null)).isEmpty();
        assertThat(bm25Service.tokenize("")).isEmpty();
    }

    @Test
    void shouldHandleVeryLongQueriesWithoutFailing() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q1", "註冊組", "休學應如何申請？", "填寫申請表。", List.of("休學", "申請"), List.of())
        );
        String longQuery = "休學".repeat(3000);

        var results = bm25Service.search(longQuery, faqs, 3);

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().faq().id()).isEqualTo("Q1");
    }

    @Test
    void shouldMatchSimplifiedChineseQueryAgainstTraditionalFaq() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q0", "彈性學制辦公室", "大一、大二、大三學生可以申請校學士嗎？", "可以。",
                        List.of("大一", "大二", "大三", "年級", "資格", "校學士"), List.of()),
                new FaqEntry("Q1", "彈性學制辦公室", "升大四的學生可以申請校學士嗎？", "不行。",
                        List.of("大四", "年級", "校學士"), List.of())
        );

        var results = bm25Service.search("校学士申请资格", faqs, 3);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("Q0");
    }

    @Test
    void shouldExpandRelativeGradeQueryForNextYear() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q0", "彈性學制辦公室", "大一、大二、大三學生可以申請校學士嗎？", "可以。",
                        List.of("申請", "大一", "大二", "大三", "年級", "資格", "校學士"), List.of()),
                new FaqEntry("Q1", "彈性學制辦公室", "升大四的學生可以申請校學士嗎？", "不行。",
                        List.of("申請", "大四", "年級", "校學士"), List.of())
        );

        var results = bm25Service.search("我今年大三，明年可以申請校學士嗎？", faqs, 2);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("Q1");
    }

    @Test
    void shouldNotAdvanceGradeAlreadyQualifiedByNextYear() {
        List<FaqEntry> faqs = List.of(
                new FaqEntry("Q0", "彈性學制辦公室", "大一、大二、大三學生可以申請校學士嗎？", "可以。",
                        List.of("申請", "大一", "大二", "大三", "年級", "資格", "校學士"), List.of()),
                new FaqEntry("Q1", "彈性學制辦公室", "升大四的學生可以申請校學士嗎？", "不行。",
                        List.of("申請", "大四", "年級", "校學士"), List.of())
        );

        var results = bm25Service.search("我明年大三，可以申請校學士嗎？", faqs, 2);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().faq().id()).isEqualTo("Q0");
    }

    @Test
    void shouldNormalizeTokenizationForSimplifiedText() {
        var tokens = bm25Service.tokenize("校学士");

        assertThat(tokens).contains("校", "學", "士", "校學", "學士");
        assertThat(tokens).doesNotContain("学");
    }
}
