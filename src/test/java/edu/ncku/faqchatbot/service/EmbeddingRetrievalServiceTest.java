package edu.ncku.faqchatbot.service;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.output.Response;
import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmbeddingRetrievalServiceTest {

    private final FaqRepository faqRepository = mock(FaqRepository.class);
    private final OllamaEmbeddingModel model = mock(OllamaEmbeddingModel.class);
    private final List<Runnable> queuedTasks = new ArrayList<>();
    private final Executor queuedExecutor = queuedTasks::add;
    private final EmbeddingRetrievalService service =
            new EmbeddingRetrievalService(faqRepository, model, 60_000L, queuedExecutor);

    private final FaqEntry faq = new FaqEntry(
            "Q1", "彈性學制辦公室", "校學士如何申請？",
            "檢附學習計畫書。", List.of("校學士", "申請"), List.of());

    @Test
    void shouldBeUnavailableBeforeIndexing() {
        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void shouldReturnEmptyForBlankQueryOrInvalidLimitWithoutCallingModel() {
        assertThat(service.search(null, List.of(faq), 5)).isEmpty();
        assertThat(service.search("  ", List.of(faq), 5)).isEmpty();
        assertThat(service.search("校學士", List.of(), 5)).isEmpty();
        assertThat(service.search("校學士", null, 5)).isEmpty();
        assertThat(service.search("校學士", List.of(faq), 0)).isEmpty();
    }

    @Test
    void shouldReturnEmptyWhenStoreHasNotBeenBuilt() {
        assertThat(service.search("校學士", List.of(faq), 5)).isEmpty();
    }

    @Test
    void shouldRetryIndexingInBackgroundAfterCooldownAndBecomeAvailable() {
        when(faqRepository.findAll()).thenReturn(List.of(faq));
        when(model.embed(any(TextSegment.class)))
                .thenThrow(new IllegalStateException("embedding down"))
                .thenThrow(new IllegalStateException("embedding down"))
                .thenReturn(Response.from(Embedding.from(new float[]{1.0f, 0.0f})));
        EmbeddingRetrievalService retrying =
                new EmbeddingRetrievalService(faqRepository, model, 0L, queuedExecutor);

        assertThat(retrying.isAvailable()).isFalse();
        verify(model, never()).embed(any(TextSegment.class));
        assertThat(queuedTasks).hasSize(1);
        runNextQueuedTask();

        assertThat(retrying.isAvailable()).isFalse();
        assertThat(queuedTasks).hasSize(1);
        runNextQueuedTask();

        assertThat(retrying.isAvailable()).isTrue();
        verify(model, times(3)).embed(any(TextSegment.class));
    }

    @Test
    void shouldRespectRetryCooldownAndPreventConcurrentRebuilds() {
        when(faqRepository.findAll()).thenReturn(List.of(faq));
        when(model.embed(any(TextSegment.class))).thenThrow(new IllegalStateException("embedding down"));
        EmbeddingRetrievalService retrying =
                new EmbeddingRetrievalService(faqRepository, model, 60_000L, queuedExecutor);

        assertThat(retrying.isAvailable()).isFalse();
        assertThat(retrying.isAvailable()).isFalse();
        assertThat(queuedTasks).hasSize(1);
        verify(model, never()).embed(any(TextSegment.class));
        runNextQueuedTask();

        assertThat(retrying.isAvailable()).isFalse();
        assertThat(retrying.isAvailable()).isFalse();
        assertThat(queuedTasks).isEmpty();
        verify(model, times(2)).embed(any(TextSegment.class));
    }

    @Test
    void shouldReturnImmediatelyWhenBackgroundRebuildIsSlow() throws Exception {
        FaqRepository repository = mock(FaqRepository.class);
        when(repository.findAll()).thenReturn(List.of(faq));
        OllamaEmbeddingModel slowModel = mock(OllamaEmbeddingModel.class);
        CountDownLatch embedStarted = new CountDownLatch(1);
        CountDownLatch releaseEmbed = new CountDownLatch(1);
        when(slowModel.embed(any(TextSegment.class))).thenAnswer(invocation -> {
            embedStarted.countDown();
            try {
                if (!releaseEmbed.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to release embedding");
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting to release embedding", exception);
            }
            return Response.from(Embedding.from(new float[]{1.0f, 0.0f}));
        });
        EmbeddingRetrievalService retrying =
                new EmbeddingRetrievalService(repository, slowModel, 0L);

        try {
            long start = System.nanoTime();
            assertThat(retrying.isAvailable()).isFalse();
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertThat(elapsedMillis).isLessThan(500L);
            assertThat(embedStarted.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(retrying.isAvailable()).isFalse();
        } finally {
            releaseEmbed.countDown();
        }

        awaitAvailable(retrying);
        assertThat(retrying.isAvailable()).isTrue();
        verify(slowModel, times(1)).embed(any(TextSegment.class));
        retrying.shutdown();
    }

    private void runNextQueuedTask() {
        assertThat(queuedTasks).isNotEmpty();
        queuedTasks.remove(0).run();
    }

    private void awaitAvailable(EmbeddingRetrievalService retrying) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!retrying.isAvailable() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
    }
}
