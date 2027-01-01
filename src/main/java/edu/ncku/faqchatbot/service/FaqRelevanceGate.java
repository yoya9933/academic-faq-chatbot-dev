package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.FaqEntry;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class FaqRelevanceGate {
    // Conservative lexical gate, not a calibrated confidence score.
    public enum Decision {
        ACCEPT,
        NO_EVIDENCE,
        UNVERIFIED_CLAIM
    }

    private static final Set<String> GENERIC_BIGRAMS = Set.of(
            "我想", "請問", "怎麼", "如何", "可以", "是否", "不能", "需要",
            "如果", "目前", "甚麼", "什麼", "怎樣", "學生", "學校", "哪些",
            "哪裡", "程序", "流程", "相關", "詳細", "幫我", "問題",
            "大學", "成大", "申請", "辦理", "條件", "資格", "規定",
            "文件", "時候", "時間", "知道", "今年", "明年", "要去", "去哪",
            "一樣", "也要", "有嗎", "的話", "然後", "另外", "還有"
    );
    static final List<String> DOMAIN_TERMS = List.of(
            "校學士", "雙學士", "雙主修", "休學", "復學", "轉系",
            "選課", "加簽", "退選", "學分", "抵免", "體育",
            "暑修", "繳費", "入學", "成績單", "輔系", "延畢",
            "諮詢", "審查", "通識", "退費"
    );
    private static final List<String> OUT_OF_SCOPE_TERMS = List.of(
            "食譜", "牛肉湯", "餐廳", "美食", "好吃",
            "旅遊", "飯店", "訂房", "機票", "股票", "期貨", "比特幣", "加密貨幣",
            "樂透", "運彩", "賭博", "彩券", "求職信", "履歷", "自傳", "情詩", "寫詩",
            "小說", "散文", "作文", "寫程式", "程式作業", "程式語言", "python", "java",
            "javascript", "面試技巧", "減肥", "瘦身", "星座", "運勢", "笑話", "遊戲攻略",
            "手機推薦", "電腦推薦"
    );
    private static final List<String> WEATHER_TERMS = List.of("天氣", "下雨", "降雨", "氣溫", "溫度", "颱風");
    private static final List<String> WEATHER_INFO_CUES = List.of(
            "天氣如何", "天氣怎樣", "天氣預報", "天氣狀況",
            "會下雨", "下雨嗎", "下雨機率", "降雨", "會降雨",
            "氣溫", "溫度", "幾度", "冷不冷", "熱不熱",
            "颱風假", "颱風預報", "颱風動態", "颱風會來", "颱風要來", "颱風會不會來"
    );
    private static final List<String> SELF_REPORT_CUES = List.of(
            "我的", "我是", "我有", "本人", "我目前", "我現在", "我今年", "我去年",
            "我成績", "我分數", "我gpa", "我平均", "我排名", "我修", "我拿", "我考",
            "我讀", "我唸", "成績", "分數", "gpa", "平均", "排名", "百分比",
            "多益", "托福", "雅思", "修了", "修過", "考了", "拿了"
    );
    private static final List<String> POLICY_NUMBER_CUES = List.of(
            "需要", "必須", "規定", "門檻", "至少", "最多", "至多", "上限", "下限",
            "超過", "未滿", "以上", "以下", "才能", "才可", "不得", "要繳", "要付",
            "要修", "要拿", "要達", "要滿", "要有", "要具備", "應繳", "應付", "須繳",
            "須付", "繳", "付", "費"
    );
    private static final String CLAUSE_DELIMITERS = "，,。.！!？?；;：:\n";
    private static final List<String> UNVERIFIED_CUES = List.of(
            "聽說", "據說", "有人說", "網路上說", "網路說", "網路盛傳", "網路傳言",
            "網路消息", "傳聞", "爆料", "內幕", "小道消息", "可靠消息", "朋友說",
            "同學說", "教授說", "老師說", "新聞說", "最新規定", "新規定", "新政策",
            "新制度", "新辦法", "偷偷改", "改成", "改為", "調高", "調降",
            "草案", "明年上路", "下學期上路", "學校宣布", "教育部宣布"
    );
    private static final String CANCELLATION_CUE = "取消";
    private static final List<String> SCHOLARSHIP_SUFFIXES = List.of("獎助學金", "獎學金", "助學金");
    private static final List<String> GENERIC_SCHOLARSHIP_PREFIXES = List.of(
            "校學士", "雙主修", "雙學士", "輔系", "彈性學制", "大學部", "研究所", "研究生",
            "碩士生", "博士生", "高中生", "學生", "新生", "學校", "本校", "成大", "校內",
            "校外", "請問", "我想", "想要", "是否能", "是否", "能不能", "可不可以",
            "有沒有", "可以", "申請", "同時", "一起", "另外", "其他", "其它", "任何",
            "哪些", "什麼", "哪個", "哪種", "這個", "那個", "獲得", "領取", "拿到",
            "參加", "關於", "我們", "他們", "還有", "以及", "或者", "幫我", "介紹", "說明",
            "資訊", "辦法", "條件", "資格", "管道", "機會", "金額", "多少", "提供", "設有",
            "設置", "發放", "頒發", "核發", "補助", "哪", "或",
            "和", "與", "跟", "的", "嗎", "呢", "能", "要", "想", "我", "他", "她", "你",
            "也", "還", "再", "去", "讀", "念", "領", "拿", "修", "有", "是", "在", "幫"
    ).stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
    private static final Pattern QUOTED_PHRASE = Pattern.compile(
            "「([^」]{2,40})」|『([^』]{2,40})』|\"([^\"]{2,40})\"|“([^”]{2,40})”|【([^】]{2,40})】"
    );
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern SCHOLARSHIP = Pattern.compile("獎助學金|獎學金|助學金");

    public Decision evaluate(String question, List<FaqEntry> faqs) {
        if (question == null || question.isBlank() || faqs == null || faqs.isEmpty()) {
            return Decision.NO_EVIDENCE;
        }
        String compactQuery = normalize(question);
        if (compactQuery.isEmpty()) {
            return Decision.NO_EVIDENCE;
        }
        if (isOutOfScope(compactQuery)) {
            return Decision.NO_EVIDENCE;
        }
        boolean hasEvidence = hasLexicalEvidence(compactQuery, faqs);
        if (containsAny(compactQuery, WEATHER_INFO_CUES)
                || (containsAny(compactQuery, WEATHER_TERMS) && !hasEvidence)) {
            return Decision.NO_EVIDENCE;
        }
        if (hasUnverifiedClaim(question, compactQuery, faqs)) {
            return Decision.UNVERIFIED_CLAIM;
        }
        return hasEvidence ? Decision.ACCEPT : Decision.NO_EVIDENCE;
    }

    public boolean hasEvidence(String question, List<FaqEntry> faqs) {
        return evaluate(question, faqs) == Decision.ACCEPT;
    }

    private boolean isOutOfScope(String compactQuery) {
        for (String term : OUT_OF_SCOPE_TERMS) {
            if (compactQuery.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasUnverifiedClaim(String question, String compactQuery, List<FaqEntry> faqs) {
        String normalized = TextNormalizer.normalize(question);
        String corpusRaw = corpusText(faqs);
        String corpusCompact = normalize(corpusRaw);
        if (corpusCompact.isEmpty()) {
            return false;
        }

        Matcher quoted = QUOTED_PHRASE.matcher(normalized);
        while (quoted.find()) {
            String phrase = firstGroup(quoted);
            String compactPhrase = normalize(phrase);
            if (compactPhrase.length() >= 2 && !corpusCompact.contains(compactPhrase)) {
                return true;
            }
        }

        for (String cue : UNVERIFIED_CUES) {
            if (compactQuery.contains(cue)) {
                return true;
            }
        }

        if (compactQuery.contains(CANCELLATION_CUE) && !hasSupportedCancellationClaim(compactQuery, faqs)) {
            return true;
        }

        Set<String> corpusNumbers = new HashSet<>();
        Matcher corpusNumber = NUMBER.matcher(corpusRaw);
        while (corpusNumber.find()) {
            corpusNumbers.add(corpusNumber.group());
        }
        Matcher queryNumber = NUMBER.matcher(normalized);
        while (queryNumber.find()) {
            String number = queryNumber.group();
            String following = normalized.substring(queryNumber.end()).stripLeading();
            if (following.startsWith("學年度") || following.startsWith("年度")) {
                continue;
            }
            if (isSelfReportedNumber(normalized, queryNumber.start(), queryNumber.end())) {
                continue;
            }
            if (!corpusNumbers.contains(number)) {
                return true;
            }
        }

        return hasUnknownScholarshipName(compactQuery, corpusCompact);
    }

    private boolean isSelfReportedNumber(String normalized, int start, int end) {
        int clauseStart = findClauseStart(normalized, start);
        int clauseEnd = findClauseEnd(normalized, end);
        String compactPrefix = normalize(normalized.substring(clauseStart, start));
        String compactClause = normalize(normalized.substring(clauseStart, clauseEnd));
        if (!compactPrefix.contains("我") && !compactPrefix.contains("本人")) {
            return false;
        }
        if (!containsAny(compactPrefix, SELF_REPORT_CUES)) {
            return false;
        }
        return !containsAny(compactClause, POLICY_NUMBER_CUES);
    }

    private int findClauseStart(String text, int index) {
        for (int i = index - 1; i >= 0; i--) {
            if (CLAUSE_DELIMITERS.indexOf(text.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return 0;
    }

    private int findClauseEnd(String text, int index) {
        for (int i = index; i < text.length(); i++) {
            if (CLAUSE_DELIMITERS.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return text.length();
    }

    private boolean containsAny(String text, List<String> terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasUnknownScholarshipName(String compactQuery, String corpusCompact) {
        Matcher matcher = SCHOLARSHIP.matcher(compactQuery);
        while (matcher.find()) {
            String suffix = matcher.group();
            int prefixStart = Math.max(0, matcher.start() - 18);
            String prefix = compactQuery.substring(prefixStart, matcher.start());
            String core = stripGenericScholarshipPrefix(prefix);
            if (core.length() < 2) {
                continue;
            }
            if (!isKnownScholarshipName(core, suffix, corpusCompact)) {
                return true;
            }
        }
        return false;
    }

    private boolean isKnownScholarshipName(String core, String suffix, String corpusCompact) {
        if (corpusCompact.contains(core + suffix)) {
            return true;
        }
        for (int start = 1; start <= core.length() - 2; start++) {
            if (corpusCompact.contains(core.substring(start) + suffix)) {
                return true;
            }
        }
        return false;
    }

    private String stripGenericScholarshipPrefix(String prefix) {
        String remaining = prefix;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String token : GENERIC_SCHOLARSHIP_PREFIXES) {
                if (remaining.startsWith(token)) {
                    remaining = remaining.substring(token.length());
                    changed = true;
                    break;
                }
            }
        }
        while (remaining.endsWith("的") || remaining.endsWith("之")) {
            remaining = remaining.substring(0, remaining.length() - 1);
        }
        return remaining;
    }

    private String firstGroup(Matcher matcher) {
        for (int i = 1; i <= matcher.groupCount(); i++) {
            if (matcher.group(i) != null) {
                return matcher.group(i);
            }
        }
        return "";
    }

    private boolean hasSupportedCancellationClaim(String compactQuery, List<FaqEntry> faqs) {
        for (FaqEntry faq : faqs) {
            if (faq == null) {
                continue;
            }
            String searchable = normalize(faqText(faq));
            if (!searchable.contains(CANCELLATION_CUE)) {
                continue;
            }
            if (hasCancellationEvidence(compactQuery, searchable)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCancellationEvidence(String query, String searchable) {
        Set<String> matched = new HashSet<>();
        for (String term : DOMAIN_TERMS) {
            if (query.contains(term) && searchable.contains(term)) {
                matched.add(term);
            }
        }
        for (int i = 0; i < query.length() - 1; i++) {
            String term = query.substring(i, i + 2);
            if (CANCELLATION_CUE.equals(term) || GENERIC_BIGRAMS.contains(term)) {
                continue;
            }
            if (searchable.contains(term)) {
                matched.add(term);
                if (matched.size() >= 2) {
                    return true;
                }
            }
        }
        return matched.size() >= 2;
    }

    private String corpusText(List<FaqEntry> faqs) {
        return faqs.stream()
                .filter(Objects::nonNull)
                .map(this::faqText)
                .collect(Collectors.joining(" "));
    }

    private String faqText(FaqEntry faq) {
        String keywords = faq.keywords() == null
                ? ""
                : faq.keywords().stream()
                        .filter(Objects::nonNull)
                        .collect(Collectors.joining(" "));
        return nullToEmpty(faq.question()) + " " + keywords + " " + nullToEmpty(faq.answer());
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private boolean hasLexicalEvidence(String query, List<FaqEntry> faqs) {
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
        return TextNormalizer.compact(text);
    }
}
