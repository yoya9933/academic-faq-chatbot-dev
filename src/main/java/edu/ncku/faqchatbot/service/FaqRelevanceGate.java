package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class FaqRelevanceGate {
    // Conservative lexical gate, not a calibrated confidence score.
    private static final Set<String> GENERIC_BIGRAMS = Set.of(
            "我想", "請問", "怎麼", "如何", "可以", "是否", "不能", "需要",
            "如果", "目前", "甚麼", "什麼", "怎樣", "學生", "學校", "哪些",
            "哪裡", "程序", "流程", "相關", "詳細", "幫我", "問題",
            "大學", "成大", "申請", "辦理", "條件", "資格", "規定",
            "文件", "時候", "時間", "知道", "今年", "明年", "要去", "去哪"
    );
    private static final List<String> DOMAIN_TERMS = List.of(
            "校學士", "雙學士", "雙主修", "休學", "復學", "轉系",
            "選課", "加簽", "退選", "學分", "抵免", "體育",
            "暑修", "繳費", "入學", "成績單", "輔系", "延畢",
            "諮詢", "審查", "通識", "退費"
    );

    public boolean hasEvidence(String question, List<FaqEntry> faqs) {
        if (question == null || question.isBlank() || faqs == null || faqs.isEmpty()) {
            return false;
        }

        String query = normalize(question);
        if (query.isEmpty()) {
            return false;
        }
        for (FaqEntry faq : faqs) {
            if (faq == null) {
                continue;
            }
            String faqQuestion = faq.question() == null ? "" : faq.question();
            String faqKeywords = faq.keywords() == null
                    ? ""
                    : faq.keywords().stream()
                            .filter(Objects::nonNull)
                            .collect(Collectors.joining(" "));
            String searchable = normalize(faqQuestion + " " + faqKeywords);
            for (String term : DOMAIN_TERMS) {
                if (query.contains(term) && searchable.contains(term)) {
                    return true;
                }
            }

            Set<String> shared = new HashSet<>();
            for (int i = 0; i < query.length() - 1; i++) {
                String term = query.substring(i, i + 2);
                if (!GENERIC_BIGRAMS.contains(term) && searchable.contains(term)) {
                    shared.add(term);
                    if (shared.size() >= 2) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private String normalize(String text) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                result.append(Character.toLowerCase(ch));
            }
        }
        return result.toString();
    }
}
