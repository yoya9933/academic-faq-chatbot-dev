package edu.ncku.faqchatbot.controller;

import edu.ncku.faqchatbot.config.ChatRateLimitFilter;
import edu.ncku.faqchatbot.config.SecurityHeadersFilter;
import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChatApiContractTest {

    @Test
    void successfulChatReturnsJsonWithConsistentSecurityAndCacheHeaders() throws Exception {
        ChatService chatService = mock(ChatService.class);
        when(chatService.chat(anyString(), anyString(), anyList()))
                .thenReturn(new ChatResponse("可以申請。", List.of(), "BM25"));
        MockMvc mockMvc = mockMvc(chatService, 100);

        MvcResult result = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"校學士如何申請？\",\"source\":\"彈性學制辦公室\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.reply").value("可以申請。"))
                .andReturn();

        assertSecurityHeaders(result);
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(result.getResponse().getHeader("Pragma")).isEqualTo("no-cache");
    }

    @Test
    void validationFailureReturns400JsonContractWithSecurityHeaders() throws Exception {
        ChatService chatService = mock(ChatService.class);
        MockMvc mockMvc = mockMvc(chatService, 100);

        MvcResult result = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"\",\"source\":\"註冊組\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("輸入內容不合法，請確認問題內容與長度。"))
                .andReturn();

        assertSecurityHeaders(result);
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void malformedJsonReturns400FormatContractWithoutInternalDetails() throws Exception {
        ChatService chatService = mock(ChatService.class);
        MockMvc mockMvc = mockMvc(chatService, 100);

        MvcResult result = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"校學士如何申請？\""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("輸入內容不合法，請確認格式。"))
                .andReturn();

        assertSecurityHeaders(result);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Exception")
                .doesNotContain("at edu.ncku");
    }

    @Test
    void unavailableServiceReturns503SafeJsonWithSecurityHeaders() throws Exception {
        ChatService chatService = mock(ChatService.class);
        when(chatService.chat(anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("http://internal:11434 stacktrace"));
        MockMvc mockMvc = mockMvc(chatService, 100);

        MvcResult result = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"校學士如何申請？\",\"source\":\"彈性學制辦公室\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("系統暫時無法完成這次查詢，請稍後再試。"))
                .andReturn();

        assertSecurityHeaders(result);
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("11434")
                .doesNotContain("stacktrace");
    }

    @Test
    void unexpectedFailureReturns500SafeJsonWithSecurityHeaders() throws Exception {
        ChatService chatService = mock(ChatService.class);
        when(chatService.chat(anyString(), anyString(), anyList()))
                .thenThrow(new RuntimeException("password=abc123"));
        MockMvc mockMvc = mockMvc(chatService, 100);

        MvcResult result = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"校學士如何申請？\",\"source\":\"彈性學制辦公室\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("系統發生未預期錯誤。"))
                .andReturn();

        assertSecurityHeaders(result);
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("abc123");
    }

    @Test
    void rateLimitedRequestReturns429JsonWithSameSecurityHeaders() throws Exception {
        ChatService chatService = mock(ChatService.class);
        when(chatService.chat(anyString(), anyString(), anyList()))
                .thenReturn(new ChatResponse("可以申請。", List.of(), "BM25"));
        MockMvc mockMvc = mockMvc(chatService, 1);
        String body = "{\"message\":\"校學士如何申請？\",\"source\":\"彈性學制辦公室\"}";

        mockMvc.perform(post("/chat").servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
        MvcResult limited = mockMvc.perform(post("/chat")
                        .servletPath("/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("請求過於頻繁，請稍後再試。"))
                .andReturn();

        assertSecurityHeaders(limited);
        assertThat(limited.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    private MockMvc mockMvc(ChatService chatService, int maxRequests) {
        return MockMvcBuilders.standaloneSetup(new ChatController(chatService))
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new SecurityHeadersFilter(), new ChatRateLimitFilter(true, maxRequests, 60))
                .build();
    }

    private void assertSecurityHeaders(MvcResult result) {
        var response = result.getResponse();
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeader("Permissions-Policy"))
                .isEqualTo("geolocation=(), microphone=(), camera=()");
        assertThat(response.getHeader("Content-Security-Policy"))
                .isEqualTo(SecurityHeadersFilter.CONTENT_SECURITY_POLICY);
    }
}
