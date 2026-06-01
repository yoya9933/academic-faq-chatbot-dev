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
}
