package edu.ncku.faqchatbot.config;

import edu.ncku.faqchatbot.service.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ChatRateLimitFilter extends OncePerRequestFilter {

    private static final String CHAT_PATH = "/chat";

    private final boolean enabled;
    private final RateLimiter rateLimiter;

    public ChatRateLimitFilter(
            @Value("${chatbot.rate-limit.enabled:true}") boolean enabled,
            @Value("${chatbot.rate-limit.max-requests:30}") int maxRequests,
            @Value("${chatbot.rate-limit.window-seconds:60}") long windowSeconds
    ) {
        this.enabled = enabled;
        this.rateLimiter = new RateLimiter(maxRequests, Math.max(1L, windowSeconds) * 1000L);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled
                || !"POST".equalsIgnoreCase(request.getMethod())
                || !CHAT_PATH.equals(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String clientKey = clientKey(request);
        if (!rateLimiter.tryAcquire(clientKey, System.currentTimeMillis())) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"請求過於頻繁，請稍後再試。\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private String clientKey(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr == null || remoteAddr.isBlank() ? "unknown" : remoteAddr;
    }
}
