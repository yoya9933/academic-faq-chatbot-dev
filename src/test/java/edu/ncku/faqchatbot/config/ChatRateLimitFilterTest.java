package edu.ncku.faqchatbot.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ChatRateLimitFilterTest {

    @Test
    void shouldReturn429AfterLimitIsExceeded() throws Exception {
        ChatRateLimitFilter filter = new ChatRateLimitFilter(true, 2, 60);

        assertThat(statusAfter(filter, "POST", "/chat")).isEqualTo(200);
        assertThat(statusAfter(filter, "POST", "/chat")).isEqualTo(200);

        MockHttpServletRequest third = request("POST", "/chat");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(third, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentAsString()).contains("請求過於頻繁");
        assertThat(response.getContentType()).startsWith("application/json");
    }

    @Test
    void shouldOnlyLimitPostChatRequests() throws Exception {
        ChatRateLimitFilter filter = new ChatRateLimitFilter(true, 1, 60);

        assertThat(statusAfter(filter, "POST", "/chat")).isEqualTo(200);
        assertThat(statusAfter(filter, "POST", "/chat")).isEqualTo(429);
        assertThat(statusAfter(filter, "GET", "/chat")).isEqualTo(200);
        assertThat(statusAfter(filter, "POST", "/health")).isEqualTo(200);
    }

    @Test
    void shouldNotLimitWhenDisabled() throws Exception {
        ChatRateLimitFilter filter = new ChatRateLimitFilter(false, 1, 60);

        for (int i = 0; i < 5; i++) {
            assertThat(statusAfter(filter, "POST", "/chat")).isEqualTo(200);
        }
    }

    private int statusAfter(ChatRateLimitFilter filter, String method, String path) throws Exception {
        MockHttpServletRequest request = request(method, path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    private MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setRemoteAddr("127.0.0.1");
        return request;
    }
}
