package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.SourceReference;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The rejected answers are ones a 2B model really gave on 2026-12-30. */
class AnswerCheckTest {

    private static final String LEAVE = "辦理時間為每學期開始至學期考試前。條件：重病，或其他（累計 2 學年為限）。";
    private static final String GRADES = "申請校學士需準備學習計畫書。沒有硬性成績門檻，也沒有 GPA 限制，但審查委員仍可能參考成績單。";

    @Test
    void shouldRejectAQuantityTheRecordsDoNotState() {
        assertThat(supported("休學最多可以休幾個學期？", "學生最多可以休兩個學期。", LEAVE)).isFalse();
        assertThat(supported("休學最多可以休幾個學期？", "休學累計以兩學年為限。", LEAVE)).isTrue();
    }

    @Test
    void shouldRejectAProhibitionTheRecordsDoNotState() {
        assertThat(supported("成績不好可以申請校學士嗎？", "成績不好不可以申請校學士。", GRADES)).isFalse();
        assertThat(supported("成績不好可以申請校學士嗎？", "申請校學士沒有硬性成績門檻。", GRADES)).isTrue();
        assertThat(supported("升大四可以申請校學士嗎？", "可以申請校學士。", "不可以。僅限一年級至三年級學生申請校學士。")).isFalse();
    }

    @Test
    void shouldRejectWordingThatDoesNotComeFromTheRecords() {
        assertThat(supported("審查結果什麼時候公告？", "具體時間點需視各系所內部流程而定，但通常會於一定期限內進行公布。",
                "不一定。完成諮詢只是必要步驟，最後仍需通過審查小組審查。")).isFalse();
        assertThat(supported("怎麼申請？", "Thinking Process: 1. Analyze the request", GRADES)).isFalse();
        assertThat(supported("怎麼申請？", ScenarioOllamaService.NO_MODEL_ANSWER, GRADES)).isFalse();
    }

    @Test
    void shouldCompareWholeNumbers() {
        assertThat(supported("期限？", "申請至1月20日止。", "申請至11月20日止。")).isFalse();
        assertThat(supported("費用？", "工本費20元。", "工本費200元。")).isFalse();
    }

    @Test
    void shouldRejectAnAnswerWithoutANumberWhenOneIsAskedFor() {
        String credits = "模組4+至少修習60學分。";
        assertThat(supported("校學士要修幾學分？", "校學士依規定修習模組學分。", credits)).isFalse();
        assertThat(supported("校學士要修幾學分？", "模組至少修習60學分。", credits)).isTrue();
        assertThat(supported("遠距課程最多可以修多少學分？", "不得超過總學分二分之一。", "遠距課程不得超過畢業總學分數之二分之一。")).isTrue();
    }

    @Test
    void shouldRejectOneSentenceMixedFromTwoRecords() {
        List<SourceReference> records = List.of(
                new SourceReference("Q1", "模組4+", "至少4個微學程，共計60學分以上。", 1.0d, List.of()),
                new SourceReference("Q2", "模組4-", "至少3個微學程，共計45學分以上。", 1.0d, List.of()));

        assertThat(AnswerCheck.isSupported("至少3個微學程，共計60學分以上。", "模組差別？", records)).isFalse();
        assertThat(AnswerCheck.isSupported("至少4個微學程，共計60學分以上。至少3個微學程，共計45學分以上。", "模組差別？", records)).isTrue();
    }

    @Test
    void shouldNotMistakeListNumbersForQuantities() {
        assertThat(supported("申請校學士要準備什麼？", "1. 學習計畫書\n2. 成績單", GRADES)).isTrue();
    }

    private static boolean supported(String question, String reply, String record) {
        return AnswerCheck.isSupported(reply, question, List.of(new SourceReference("Q1", "", record, 1.0d, List.of())));
    }
}
