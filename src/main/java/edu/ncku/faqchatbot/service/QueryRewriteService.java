package edu.ncku.faqchatbot.service;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class QueryRewriteService {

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
