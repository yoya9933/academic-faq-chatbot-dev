package edu.ncku.faqchatbot.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int maxRequests;
    private final long windowMillis;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(int maxRequests, long windowMillis) {
        this.maxRequests = maxRequests;
        this.windowMillis = Math.max(1L, windowMillis);
    }

    public boolean tryAcquire(String key, long nowMillis) {
        if (maxRequests <= 0) {
            return true;
        }
        String safeKey = key == null || key.isBlank() ? "unknown" : key;
        cleanupIfNeeded(nowMillis);
        boolean[] allowed = {false};
        windows.compute(safeKey, (ignored, existing) -> {
            if (existing == null || nowMillis < existing.windowStart() || nowMillis - existing.windowStart() >= windowMillis) {
                allowed[0] = true;
                return new Window(nowMillis, 1);
            }
            if (existing.count() >= maxRequests) {
                return existing;
            }
            allowed[0] = true;
            return new Window(existing.windowStart(), existing.count() + 1);
        });
        return allowed[0];
    }

    private void cleanupIfNeeded(long nowMillis) {
        if (windows.size() < CLEANUP_THRESHOLD) {
            return;
        }
        windows.entrySet().removeIf(entry -> nowMillis - entry.getValue().windowStart() >= windowMillis);
    }

    private record Window(long windowStart, int count) {
    }
}
