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
        List<String> queryTokens = tokenize(boundedQuery);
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
            score = applyIntentAdjustments(boundedQuery, candidates.get(i), score);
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
        List<String> tokens = new ArrayList<>();
        StringBuilder latinBuffer = new StringBuilder();

        for (char ch : text.toCharArray()) {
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
        addChineseNgrams(text, tokens);
        return tokens;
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

        return score;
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
        return text == null ? "" : text.replaceAll("\\s+", "");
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
