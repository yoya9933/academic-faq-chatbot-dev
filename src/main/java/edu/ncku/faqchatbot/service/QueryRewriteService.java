package edu.ncku.faqchatbot.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class QueryRewriteService {

    private final PromptService promptService;
    private final OllamaService ollamaService;
    private static final int MAX_CACHE_ENTRIES = 256;
    private final Map<RewriteKey, String> cache = new ConcurrentHashMap<>();

    public QueryRewriteService(PromptService promptService, OllamaService ollamaService) {
        this.promptService = promptService;
        this.ollamaService = ollamaService;
    }

    public String rewrite(String userQuestion, String source) {
        RewriteKey key = new RewriteKey(source, userQuestion.strip());
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }

        String prompt = promptService.buildRewritePrompt(userQuestion, source);
        try {
            String rewritten = ollamaService.generate(prompt);
            String normalized = normalizeRewrite(rewritten, userQuestion);

            String result = normalized.isBlank() ? userQuestion : normalized;
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
            cache.put(key, result);
            return result;
        } catch (IllegalStateException exception) {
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
            return singleLine.substring(3).trim();
        }
        return singleLine;
    }

    private record RewriteKey(String source, String question) {
    }
}
