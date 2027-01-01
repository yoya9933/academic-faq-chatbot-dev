package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class BM25Service {

    private static final double K1 = 1.5d;
    private static final double B = 0.75d;
    private static final int MAX_QUERY_CHARS = 1000;
    private static final String GRADE_CLAUSE_DELIMITERS = "，,。.！!？?；;：:\n";

    public List<RetrievedFaq> search(String query, List<FaqEntry> faqs, int limit) {
        if (query == null || query.isBlank() || faqs == null || faqs.isEmpty() || limit <= 0) {
            return List.of();
        }

        List<FaqEntry> candidates = faqs.stream()
                .filter(Objects::nonNull)
                .toList();
        if (candidates.isEmpty()) {
            return List.of();
        }

        String boundedQuery = query.length() > MAX_QUERY_CHARS ? query.substring(0, MAX_QUERY_CHARS) : query;
        String normalizedQuery = TextNormalizer.normalize(boundedQuery);
        List<String> queryTokens = tokenize(expandQuery(normalizedQuery));
        if (queryTokens.isEmpty()) {
            return List.of();
        }

        List<List<String>> docTokens = candidates.stream()
                .map(this::toDocumentText)
                .map(this::tokenize)
                .toList();

        double averageLength = docTokens.stream()
                .mapToInt(List::size)
                .average()
                .orElse(1.0d);
        if (averageLength <= 0.0d) {
            averageLength = 1.0d;
        }

        Map<String, Integer> documentFrequencies = buildDocumentFrequencies(docTokens);
        List<RetrievedFaq> ranked = new ArrayList<>();

        for (int i = 0; i < candidates.size(); i++) {
            double score = score(queryTokens, docTokens.get(i), documentFrequencies, candidates.size(), averageLength);
            score = applyIntentAdjustments(normalizedQuery, candidates.get(i), score);
            if (score > 0.0d) {
                ranked.add(new RetrievedFaq(candidates.get(i), score));
            }
        }

        return ranked.stream()
                .sorted(Comparator.comparingDouble(RetrievedFaq::score).reversed())
                .limit(limit)
                .toList();
    }

    public List<String> tokenize(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        String normalized = TextNormalizer.normalize(text);
        List<String> tokens = new ArrayList<>();
        StringBuilder latinBuffer = new StringBuilder();

        for (char ch : normalized.toCharArray()) {
            if (Character.isISOControl(ch) || Character.isWhitespace(ch) || isPunctuation(ch)) {
                flushLatinBuffer(tokens, latinBuffer);
                continue;
            }

            if (isChinese(ch)) {
                flushLatinBuffer(tokens, latinBuffer);
                tokens.add(String.valueOf(ch));
                continue;
            }

            latinBuffer.append(Character.toLowerCase(ch));
        }

        flushLatinBuffer(tokens, latinBuffer);
        addChineseNgrams(normalized, tokens);
        return tokens;
    }

    private String expandQuery(String normalizedQuery) {
        String compact = normalizedQuery.replaceAll("\\s+", "");
        StringBuilder expanded = new StringBuilder(normalizedQuery);
        if (containsAny(compact, "不見", "弄丟", "丟了", "找不到", "遺失")) {
            expanded.append(" 遺失");
            if (compact.contains("學生證") || compact.contains("證件") || compact.contains("卡片")) {
                expanded.append(" 掛失");
            }
        }
        if (containsAny(compact, "什麼時候", "甚麼時候", "何時", "幾時", "啥時")) {
            expanded.append(" 何時");
        }
        return expanded.toString();
    }

    private boolean containsAny(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private double score(
            List<String> queryTokens,
            List<String> docTokens,
            Map<String, Integer> documentFrequencies,
            int documentCount,
            double averageLength
    ) {
        Map<String, Integer> termFrequency = buildTermFrequency(docTokens);
        double score = 0.0d;

        for (String token : queryTokens) {
            int frequency = termFrequency.getOrDefault(token, 0);
            if (frequency == 0) {
                continue;
            }

            int documentFrequency = documentFrequencies.getOrDefault(token, 0);
            double idf = Math.log(1.0d + (documentCount - documentFrequency + 0.5d) / (documentFrequency + 0.5d));
            double numerator = frequency * (K1 + 1.0d);
            double denominator = frequency + K1 * (1.0d - B + B * docTokens.size() / averageLength);
            score += idf * (numerator / denominator);
        }

        return score;
    }

    private Map<String, Integer> buildDocumentFrequencies(List<List<String>> docTokens) {
        Map<String, Integer> frequencies = new HashMap<>();
        for (List<String> tokens : docTokens) {
            tokens.stream()
                    .filter(Objects::nonNull)
                    .distinct()
                    .forEach(token -> frequencies.merge(token, 1, Integer::sum));
        }
        return frequencies;
    }

    private Map<String, Integer> buildTermFrequency(List<String> tokens) {
        return tokens.stream().collect(Collectors.toMap(token -> token, token -> 1, Integer::sum, HashMap::new));
    }

    private String toDocumentText(FaqEntry faq) {
        String question = faq.question() == null ? "" : faq.question();
        String answer = faq.answer() == null ? "" : faq.answer();
        String keywordText = faq.keywords() == null
                ? ""
                : faq.keywords().stream()
                        .filter(Objects::nonNull)
                        .collect(Collectors.joining(" "));
        return String.format(
                Locale.ROOT,
                "%s %s %s %s %s %s %s",
                question,
                question,
                question,
                keywordText,
                keywordText,
                keywordText,
                answer
        );
    }

    private double applyIntentAdjustments(String query, FaqEntry faq, double score) {
        if (score <= 0.0d) {
            return score;
        }

        String normalizedQuery = normalize(query);
        String question = normalize(faq.question() == null ? "" : faq.question());
        String keywordText = normalize(faq.keywords() == null
                ? ""
                : faq.keywords().stream().filter(Objects::nonNull).collect(Collectors.joining(" ")));

        if (isGeneralLeaveOfAbsenceQuery(normalizedQuery)
                && (question.contains("繼續休學") || keywordText.contains("繼續休學") || question.contains("目前休學中"))) {
            return score * 0.35d;
        }

        if (isGeneralLeaveOfAbsenceQuery(normalizedQuery)
                && (question.contains("休學應如何申請") || keywordText.contains("休學手續") || keywordText.contains("辦理休學"))) {
            return score * 1.5d;
        }

        if (normalizedQuery.contains("明年")) {
            String[] gradePairs = {"大一|大二", "大二|大三", "大三|大四"};
            for (String pair : gradePairs) {
                String[] grades = pair.split("\\|");
                if (hasCurrentGrade(normalizedQuery, grades[0]) && question.contains(grades[1])) {
                    return score * 2.0d;
                }
            }
        }

        if (isGradeRangeQuery(normalizedQuery) && question.contains("大一") && question.contains("大三")) {
            return score * 2.0d;
        }

        if (normalizedQuery.contains("轉系")
                && containsAny(normalizedQuery, "什麼時候", "甚麼時候", "何時", "幾時", "時間")) {
            if (question.contains("何時") || question.contains("辦理") || keywordText.contains("行事曆")) {
                return score * 1.8d;
            }
            if (question.contains("已核准") || question.contains("學號")) {
                return score * 0.7d;
            }
        }

        if (normalizedQuery.contains("校學士")
                && containsAny(normalizedQuery, "是什麼", "什麼是")
                && normalizedQuery.contains("申請")
                && !containsAny(normalizedQuery, "差別", "差異", "不同", "比較", "一樣")
                && question.contains("大一") && question.contains("大三") && question.contains("申請")) {
            return score * 1.8d;
        }

        String lowerQuery = normalizedQuery.toLowerCase(Locale.ROOT);
        if (normalizedQuery.contains("校學士")
                && (normalizedQuery.contains("成績") || lowerQuery.contains("gpa"))
                && (question.contains("成績") || keywordText.contains("成績")
                        || question.contains("gpa") || keywordText.contains("gpa"))) {
            return score * 2.0d;
        }

        if (normalizedQuery.contains("大四")
                && normalizedQuery.contains("校學士")
                && normalizedQuery.contains("申請")) {
            if (question.contains("大四")) {
                return score * 2.2d;
            }
            if (question.contains("大一") && question.contains("大二") && question.contains("大三")) {
                return score * 0.6d;
            }
        }

        if (normalizedQuery.contains("學位名稱")) {
            if (question.contains("學位名稱")) {
                return score * 2.0d;
            }
            if (question.contains("畢業證書")) {
                return score * 0.7d;
            }
        }

        if (normalizedQuery.contains("獎勵優秀高中生就讀獎學金")
                && question.contains("獎勵優秀高中生就讀獎學金")) {
            return score * 2.0d;
        }

        return score;
    }

    private boolean hasCurrentGrade(String query, String grade) {
        int from = 0;
        while (from < query.length()) {
            int index = query.indexOf(grade, from);
            if (index < 0) {
                return false;
            }
            int clauseStart = 0;
            for (int i = index - 1; i >= 0; i--) {
                if (GRADE_CLAUSE_DELIMITERS.indexOf(query.charAt(i)) >= 0) {
                    clauseStart = i + 1;
                    break;
                }
            }
            String context = query.substring(clauseStart, index);
            if (!context.contains("明年") && !context.contains("後年")) {
                return true;
            }
            from = index + grade.length();
        }
        return false;
    }

    private boolean isGradeRangeQuery(String normalizedQuery) {
        return normalizedQuery.contains("年級")
                && containsAny(normalizedQuery, "什麼", "哪些", "哪個", "哪幾", "幾個", "幾年");
    }

    private boolean isGeneralLeaveOfAbsenceQuery(String normalizedQuery) {
        return normalizedQuery.contains("休學")
                && (normalizedQuery.contains("申請") || normalizedQuery.contains("辦") || normalizedQuery.contains("手續"))
                && !normalizedQuery.contains("繼續")
                && !normalizedQuery.contains("期滿")
                && !normalizedQuery.contains("目前休學")
                && !normalizedQuery.contains("延長");
    }

    private String normalize(String text) {
        return text == null ? "" : TextNormalizer.normalize(text).replaceAll("\\s+", "");
    }

    private void addChineseNgrams(String text, List<String> tokens) {
        List<Character> chineseChars = new ArrayList<>();
        for (char ch : text.toCharArray()) {
            if (isChinese(ch)) {
                chineseChars.add(ch);
            } else {
                addNgrams(chineseChars, tokens);
                chineseChars.clear();
            }
        }
        addNgrams(chineseChars, tokens);
    }

    private void addNgrams(List<Character> chars, List<String> tokens) {
        for (int size = 2; size <= 3; size++) {
            if (chars.size() < size) {
                continue;
            }
            for (int i = 0; i <= chars.size() - size; i++) {
                StringBuilder token = new StringBuilder();
                for (int j = 0; j < size; j++) {
                    token.append(chars.get(i + j));
                }
                tokens.add(token.toString());
            }
        }
    }

    private void flushLatinBuffer(List<String> tokens, StringBuilder latinBuffer) {
        if (!latinBuffer.isEmpty()) {
            tokens.add(latinBuffer.toString());
            latinBuffer.setLength(0);
        }
    }

    private boolean isChinese(char ch) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(ch);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS;
    }

    private boolean isPunctuation(char ch) {
        int type = Character.getType(ch);
        return type == Character.CONNECTOR_PUNCTUATION
                || type == Character.DASH_PUNCTUATION
                || type == Character.START_PUNCTUATION
                || type == Character.END_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION
                || type == Character.INITIAL_QUOTE_PUNCTUATION
                || type == Character.FINAL_QUOTE_PUNCTUATION
                || ch == '，'
                || ch == '。'
                || ch == '、'
                || ch == '！'
                || ch == '？'
                || ch == '；'
                || ch == '：'
                || ch == '（'
                || ch == '）'
                || ch == '《'
                || ch == '》'
                || ch == '【'
                || ch == '】'
                || ch == '「'
                || ch == '」'
                || ch == '『'
                || ch == '』'
                || ch == '…';
    }
}
