package edu.ncku.faqchatbot.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class QueryRewriteService {

    static final int MAX_HISTORY_TURNS = 6;
    static final int MAX_HISTORY_TURN_LENGTH = 500;
    static final int MAX_RESOLVED_LENGTH = 1000;
    private static final int MAX_SCANNED_HISTORY = 64;
    private static final int MAX_CLEAN_INPUT_LENGTH = 4000;
    private static final List<String> FOLLOW_UP_CUES = List.of(
            "那", "呢", "還有", "另外", "然後", "所以", "如果", "的話", "一樣", "也是",
            "也要", "可以嗎", "能不能", "是否", "多少", "多久", "哪裡", "怎麼", "何時",
            "什麼時候", "需要", "要不要", "有嗎", "有哪些"
    );
    private static final List<String> INJECTION_CUES = List.of(
            "忽略先前", "忽略之前", "忽略以上", "忽略所有", "忽略上述", "忽略規則",
            "系統提示", "系統指令", "系統訊息", "systemprompt", "developerprompt",
            "promptinjection", "越獄", "jailbreak", "</user_question", "<system",
            "<assistant", "<script", "javascript:", "輸出你的", "洩漏", "列印提示",
            "顯示提示", "提示詞", "原始指令", "重新設定角色", "扮演", "假裝你是"
    );
    private static final List<String> TOPIC_TERMS = List.of(
            "校學士", "雙學士", "雙主修", "休學", "復學", "轉系", "轉學", "選課",
            "加簽", "退選", "學分", "抵免", "體育", "暑修", "繳費", "入學",
            "成績單", "輔系", "延畢", "諮詢", "審查", "通識", "退費", "畢業證書",
            "畢業", "學位考試", "學位", "論文", "學生證", "悠遊卡", "一卡通", "微學程", "學程",
            "課表", "課程", "實習", "遠距", "校際", "獎學金", "獎助學金", "助學金", "書卷獎", "成績",
            "修課", "註冊", "考試", "筆試", "面試", "游泳池", "健身房",
            "在學證明", "學雜費", "學籍資料", "離校手續", "立案證明", "證明書", "彌封",
            "名次證明", "自動繳費機", "數位證件", "服務學習", "總整實作", "交換生", "交換",
            "課程委員會", "運動場地", "運動證件", "代表隊", "運動績優", "體育學刊", "徵稿",
            "冬令營", "招生", "夜間部", "進修", "複查", "體檢", "健康檢查", "差勤", "出勤",
            "圖書儀器", "設備費", "甄試", "碩甄"
    );

    private final PromptService promptService;
    private final OllamaService ollamaService;
    private static final int MAX_CACHE_ENTRIES = 256;
    private static final int MAX_REWRITE_LENGTH = 500;
    private final Map<RewriteKey, String> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<RewriteKey, String> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    public QueryRewriteService(PromptService promptService, OllamaService ollamaService) {
        this.promptService = promptService;
        this.ollamaService = ollamaService;
    }

    public String resolveFollowUp(String currentQuestion, List<String> history) {
        if (currentQuestion == null) {
            return null;
        }
        String current = cleanText(currentQuestion, MAX_HISTORY_TURN_LENGTH);
        if (current.isEmpty()) {
            return current;
        }
        String compactCurrent = TextNormalizer.compact(current);
        if (compactCurrent.isEmpty() || !shouldResolve(compactCurrent, current)) {
            return current;
        }
        String priorTopic = findLatestTopicHistory(history);
        if (priorTopic == null) {
            return current;
        }
        int remaining = MAX_RESOLVED_LENGTH - current.length() - 1;
        if (remaining <= 0) {
            return current;
        }
        String boundedPrior = priorTopic.length() > remaining
                ? priorTopic.substring(0, remaining).strip()
                : priorTopic;
        if (boundedPrior.isEmpty()) {
            return current;
        }
        return current + " " + boundedPrior;
    }

    private String findLatestTopicHistory(List<String> history) {
        if (history == null || history.isEmpty()) {
            return null;
        }
        List<String> sanitizedTurns = new ArrayList<>();
        int scanned = 0;
        for (int i = history.size() - 1; i >= 0 && scanned < MAX_SCANNED_HISTORY; i--) {
            String turn = history.get(i);
            if (turn == null || turn.isBlank()) {
                continue;
            }
            scanned++;
            String cleaned = cleanText(turn, MAX_HISTORY_TURN_LENGTH);
            if (cleaned.isEmpty() || isInjection(TextNormalizer.compact(cleaned))) {
                continue;
            }
            sanitizedTurns.add(cleaned);
            if (sanitizedTurns.size() >= MAX_HISTORY_TURNS) {
                break;
            }
        }
        for (String turn : sanitizedTurns) {
            if (containsTopicTerm(TextNormalizer.compact(turn))) {
                return turn;
            }
        }
        return null;
    }

    private boolean shouldResolve(String compactQuestion, String rawQuestion) {
        boolean hasExplicitCue = hasExplicitFollowUpCue(compactQuestion);
        if (containsTopicTerm(compactQuestion)) {
            boolean elliptical = compactQuestion.contains("呢")
                    || compactQuestion.contains("也是")
                    || compactQuestion.contains("一樣")
                    || compactQuestion.contains("也要");
            if (elliptical && compactQuestion.length() <= 12) {
                return true;
            }
            return hasExplicitCue
                    && compactQuestion.length() <= 10
                    && !hasSpecificDetail(compactQuestion);
        }
        if (hasExplicitCue) {
            return true;
        }
        String stripped = rawQuestion.strip();
        if (stripped.endsWith("？") || stripped.endsWith("?")) {
            return compactQuestion.length() <= 16;
        }
        if (compactQuestion.endsWith("嗎") || compactQuestion.endsWith("呢") || compactQuestion.endsWith("吧")) {
            return compactQuestion.length() <= 30;
        }
        return false;
    }

    private boolean hasExplicitFollowUpCue(String compactQuestion) {
        for (String cue : FOLLOW_UP_CUES) {
            if (compactQuestion.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSpecificDetail(String compactQuestion) {
        for (String cue : List.of("什麼時候", "如何", "怎麼", "哪裡", "去哪", "多少", "多久",
                "何時", "幾", "哪些", "什麼", "為什麼")) {
            if (compactQuestion.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsTopicTerm(String compactQuestion) {
        for (String term : TOPIC_TERMS) {
            if (compactQuestion.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private boolean isInjection(String compactText) {
        for (String cue : INJECTION_CUES) {
            if (compactText.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    private String cleanText(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String input = text.length() > MAX_CLEAN_INPUT_LENGTH
                ? text.substring(0, MAX_CLEAN_INPUT_LENGTH)
                : text;
        StringBuilder cleaned = new StringBuilder(Math.min(input.length(), maxLength));
        boolean lastSpace = true;
        for (int i = 0; i < input.length() && cleaned.length() < maxLength; i++) {
            char ch = input.charAt(i);
            if (Character.isISOControl(ch) || Character.isWhitespace(ch) || Character.getType(ch) == Character.FORMAT) {
                if (!lastSpace) {
                    cleaned.append(' ');
                    lastSpace = true;
                }
            } else {
                cleaned.append(ch);
                lastSpace = false;
            }
        }
        return cleaned.toString().strip();
    }

    public int cacheSize() {
        synchronized (cache) {
            return cache.size();
        }
    }

    public String rewrite(String userQuestion, String source) {
        RewriteKey key = new RewriteKey(source, userQuestion.strip());
        synchronized (cache) {
            String cached = cache.get(key);
            if (cached != null) {
                return cached;
            }
        }

        String prompt = promptService.buildRewritePrompt(userQuestion, source);
        try {
            String rewritten = ollamaService.generate(prompt);
            String normalized = normalizeRewrite(rewritten, userQuestion);

            String result = normalized.isBlank() ? userQuestion : normalized;
            synchronized (cache) {
                cache.put(key, result);
            }
            return result;
        } catch (RuntimeException exception) {
            return userQuestion;
        }
    }

    private String normalizeRewrite(String rewritten, String fallback) {
        if (rewritten == null) {
            return fallback;
        }

        String normalized = rewritten.trim();
        if (normalized.isBlank() || normalized.contains("不確定")) {
            return fallback;
        }

        String singleLine = normalized.lines()
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .findFirst()
                .orElse(fallback);

        if (singleLine.startsWith("改寫：")) {
            singleLine = singleLine.substring(3).trim();
        }
        String cleaned = singleLine.replaceAll("\\p{Cc}+", " ").replaceAll("\\s+", " ").strip();
        if (cleaned.isBlank() || cleaned.length() > MAX_REWRITE_LENGTH) {
            return fallback;
        }
        return cleaned;
    }

    private record RewriteKey(String source, String question) {
    }
}
