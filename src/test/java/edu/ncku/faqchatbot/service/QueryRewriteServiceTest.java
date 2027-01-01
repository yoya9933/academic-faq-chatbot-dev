package edu.ncku.faqchatbot.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QueryRewriteServiceTest {

    private final PromptService promptService = new PromptService();
    private final OllamaService ollamaService = mock(OllamaService.class);
    private final QueryRewriteService queryRewriteService = new QueryRewriteService(promptService, ollamaService);

    @Test
    void shouldReturnRewrittenQuery() {
        when(ollamaService.generate(anyString())).thenReturn("升大四的學生可以申請校學士嗎？");

        String rewritten = queryRewriteService.rewrite("我今年大三，我明年能申請校學士嗎？", "彈性學制辦公室");

        assertThat(rewritten).isEqualTo("升大四的學生可以申請校學士嗎？");
    }

    @Test
    void shouldFallBackToOriginalQuestionWhenRewriteFails() {
        when(ollamaService.generate(anyString())).thenThrow(new IllegalStateException("ollama down"));

        String rewritten = queryRewriteService.rewrite("已具備雙主修身份可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(rewritten).isEqualTo("已具備雙主修身份可以申請校學士嗎？");
    }

    @Test
    void shouldBoundCacheEvenForManyUniqueQuestions() {
        when(ollamaService.generate(anyString())).thenReturn("重寫後的問題");
        for (int i = 0; i < 300; i++) {
            assertThat(queryRewriteService.rewrite("校學士問題" + i, "彈性學制辦公室"))
                    .isEqualTo("重寫後的問題");
        }

        // Earlier entries are evicted when the configured cache bound is reached.
        assertThat(queryRewriteService.rewrite("校學士問題0", "彈性學制辦公室"))
                .isEqualTo("重寫後的問題");
        org.mockito.Mockito.verify(ollamaService, org.mockito.Mockito.times(301))
                .generate(anyString());
    }

    @Test
    void shouldFallBackWhenRewriteIsTooLongOrBlank() {
        when(ollamaService.generate(anyString())).thenReturn("校".repeat(501));

        String rewritten = queryRewriteService.rewrite("我明年可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(rewritten).isEqualTo("我明年可以申請校學士嗎？");
    }

    @Test
    void shouldStripPrefixAndControlCharactersFromRewrite() {
        when(ollamaService.generate(anyString()))
                .thenReturn("改寫：\u0007升大四的學生可以申請校學士嗎？ \n第二行說明");

        String rewritten = queryRewriteService.rewrite("我今年大三，明年可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(rewritten).isEqualTo("升大四的學生可以申請校學士嗎？");
    }

    @Test
    void shouldFallBackWhenModelReturnsRefusalOrBlank() {
        when(ollamaService.generate(anyString())).thenReturn("不確定，請聯絡系辦");
        assertThat(queryRewriteService.rewrite("我今年大三可以申請校學士嗎？", "彈性學制辦公室"))
                .isEqualTo("我今年大三可以申請校學士嗎？");

        when(ollamaService.generate(anyString())).thenReturn("   ");
        assertThat(queryRewriteService.rewrite("我今年大四可以申請校學士嗎？", "彈性學制辦公室"))
                .isEqualTo("我今年大四可以申請校學士嗎？");
    }

    @Test
    void shouldFallBackOnUnexpectedRuntimeException() {
        when(ollamaService.generate(anyString())).thenThrow(new IllegalArgumentException("bad response"));

        String rewritten = queryRewriteService.rewrite("已具備雙主修身份可以申請校學士嗎？", "彈性學制辦公室");

        assertThat(rewritten).isEqualTo("已具備雙主修身份可以申請校學士嗎？");
    }
}
