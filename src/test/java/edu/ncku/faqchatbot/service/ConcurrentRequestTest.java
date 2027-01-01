package edu.ncku.faqchatbot.service;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.output.Response;
import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConcurrentRequestTest {

    private static final int THREADS = 16;
    private static final int REQUESTS_PER_THREAD = 200;

    @Test
    void shouldHandle16ThreadsBy200ChatRequestsWithSharedServices() throws Exception {
        FaqRepository faqRepository = mock(FaqRepository.class);
        List<FaqEntry> faqs = List.of(
                new FaqEntry(
                        "Q1",
                        "彈性學制辦公室",
                        "大一、大二、大三學生可以申請校學士嗎？",
                        "可以，依公告提出申請。",
                        List.of("校學士", "申請", "大三"),
                        List.of()
                ),
                new FaqEntry(
                        "PE-Q1",
                        "彈性學制辦公室",
                        "獎勵優秀高中生就讀獎學金如何申請？",
                        "依公告提出申請。",
                        List.of("獎學金", "高中生"),
                        List.of()
                )
        );
        when(faqRepository.findBySource("彈性學制辦公室")).thenReturn(faqs);
        when(faqRepository.findAll()).thenReturn(faqs);

        OllamaEmbeddingModel embeddingModel = mock(OllamaEmbeddingModel.class);
        when(embeddingModel.embed(any(TextSegment.class)))
                .thenReturn(Response.from(Embedding.from(new float[]{1.0f, 0.0f, 0.0f, 0.0f})));
        when(embeddingModel.embed(anyString()))
                .thenReturn(Response.from(Embedding.from(new float[]{1.0f, 0.0f, 0.0f, 0.0f})));
        EmbeddingRetrievalService embeddingRetrievalService =
                new EmbeddingRetrievalService(faqRepository, embeddingModel, 0L);
        embeddingRetrievalService.index();
        assertThat(embeddingRetrievalService.isAvailable()).isTrue();

        HybridRetrievalService hybridRetrievalService =
                new HybridRetrievalService(new BM25Service(), embeddingRetrievalService);
        OllamaService ollamaService = mock(OllamaService.class);
        when(ollamaService.generate(anyString())).thenReturn("校學士可以申請嗎？");
        QueryRewriteService queryRewriteService =
                new QueryRewriteService(new PromptService(), ollamaService);
        ChatService chatService = new ChatService(
                faqRepository,
                hybridRetrievalService,
                new FaqRelevanceGate(),
                queryRewriteService,
                new PromptService(),
                ollamaService,
                null,
                "",
                true,
                12
        );

        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new java.util.ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                final int threadId = thread;
                futures.add(executor.submit(() -> {
                    start.await();
                    int completed = 0;
                    for (int i = 0; i < REQUESTS_PER_THREAD; i++) {
                        var response = switch ((threadId + i) % 3) {
                            case 0 -> chatService.chat(
                                    "我今年大三想申請校學士，可以嗎？",
                                    "彈性學制辦公室",
                                    List.of()
                            );
                            case 1 -> chatService.chat(
                                    "那可以嗎？",
                                    "彈性學制辦公室",
                                    List.of("校學士怎麼申請？")
                            );
                            default -> chatService.chat(
                                    "獎勵優秀高中生就讀獎學金怎麼申請？",
                                    "彈性學制辦公室",
                                    List.of()
                            );
                        };
                        if (response.reply() == null || response.reply().isBlank()
                                || response.sources().isEmpty()) {
                            throw new AssertionError("Unexpected abstain under concurrency: "
                                    + response.retrievalMethod());
                        }
                        completed++;
                    }
                    return completed;
                }));
            }
            start.countDown();
            int total = 0;
            for (Future<Integer> future : futures) {
                total += future.get(60, TimeUnit.SECONDS);
            }
            assertThat(total).isEqualTo(THREADS * REQUESTS_PER_THREAD);
            assertThat(queryRewriteService.cacheSize()).isLessThanOrEqualTo(256);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldAllowExactLimitUnderConcurrentRateLimiterAccess() throws Exception {
        int totalRequests = THREADS * REQUESTS_PER_THREAD;
        RateLimiter limiter = new RateLimiter(totalRequests / 2, 60_000L);
        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        try {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < REQUESTS_PER_THREAD; i++) {
                        if (limiter.tryAcquire("shared-client", 1_000L)) {
                            allowed.incrementAndGet();
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(allowed.get()).isEqualTo(totalRequests / 2);
        assertThat(limiter.tryAcquire("shared-client", 1_000L)).isFalse();
        assertThat(limiter.tryAcquire("other-client", 1_000L)).isTrue();
    }
}
