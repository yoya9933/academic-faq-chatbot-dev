package edu.ncku.faqchatbot.service;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Service
public class EmbeddingRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingRetrievalService.class);
    private static final long DEFAULT_RETRY_COOLDOWN_MILLIS = 30_000L;

    private final FaqRepository faqRepository;
    private final OllamaEmbeddingModel embeddingModel;
    private final long retryCooldownMillis;
    private final Executor indexRebuildExecutor;
    private final AtomicBoolean indexRebuildInProgress = new AtomicBoolean(false);
    private final Object indexLock = new Object();
    private volatile InMemoryEmbeddingStore<TextSegment> store;
    private volatile boolean available = false;
    private volatile long nextRetryAtMillis = 0L;

    @Autowired
    public EmbeddingRetrievalService(
            FaqRepository faqRepository,
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.embedding-model}") String embeddingModelName
    ) {
        this(
                faqRepository,
                OllamaEmbeddingModel.builder()
                        .baseUrl(baseUrl)
                        .modelName(embeddingModelName)
                        .build(),
                DEFAULT_RETRY_COOLDOWN_MILLIS
        );
    }

    EmbeddingRetrievalService(FaqRepository faqRepository, OllamaEmbeddingModel embeddingModel, long retryCooldownMillis) {
        this(faqRepository, embeddingModel, retryCooldownMillis, newIndexRebuildExecutor());
    }

    EmbeddingRetrievalService(
            FaqRepository faqRepository,
            OllamaEmbeddingModel embeddingModel,
            long retryCooldownMillis,
            Executor indexRebuildExecutor
    ) {
        this.faqRepository = faqRepository;
        this.embeddingModel = embeddingModel;
        this.retryCooldownMillis = Math.max(0L, retryCooldownMillis);
        this.indexRebuildExecutor = indexRebuildExecutor;
    }

    private static ExecutorService newIndexRebuildExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "embedding-index-rebuild");
            thread.setDaemon(true);
            return thread;
        });
    }

    @PostConstruct
    void index() {
        synchronized (indexLock) {
            indexLocked();
        }
    }

    @PreDestroy
    void shutdown() {
        if (indexRebuildExecutor instanceof ExecutorService executorService) {
            executorService.shutdownNow();
        }
    }

    private void indexLocked() {
        InMemoryEmbeddingStore<TextSegment> freshStore = new InMemoryEmbeddingStore<>();
        List<FaqEntry> faqs = faqRepository.findAll();
        List<FaqEntry> candidates = faqs == null ? List.of() : faqs;
        int indexedCount = 0;

        for (FaqEntry faq : candidates) {
            if (faq != null && indexFaq(freshStore, faq)) {
                indexedCount++;
            }
        }

        store = freshStore;
        available = indexedCount > 0;
        nextRetryAtMillis = System.currentTimeMillis() + retryCooldownMillis;
        if (available) {
            log.info("Embedding index built with {}/{} FAQs", indexedCount, candidates.size());
        } else {
            log.warn("Embedding model unavailable, falling back to BM25 only.");
        }
    }

    public boolean isAvailable() {
        if (available) {
            return true;
        }
        if (System.currentTimeMillis() < nextRetryAtMillis) {
            return false;
        }
        scheduleIndexRebuild();
        return false;
    }

    private void scheduleIndexRebuild() {
        if (!indexRebuildInProgress.compareAndSet(false, true)) {
            return;
        }
        try {
            indexRebuildExecutor.execute(() -> {
                try {
                    synchronized (indexLock) {
                        indexLocked();
                    }
                } catch (RuntimeException exception) {
                    nextRetryAtMillis = System.currentTimeMillis() + retryCooldownMillis;
                    log.warn("Background embedding index rebuild failed: {}", exception.getClass().getSimpleName());
                } finally {
                    indexRebuildInProgress.set(false);
                }
            });
        } catch (RuntimeException exception) {
            indexRebuildInProgress.set(false);
            nextRetryAtMillis = System.currentTimeMillis() + retryCooldownMillis;
            log.warn("Could not schedule embedding index rebuild: {}", exception.getClass().getSimpleName());
        }
    }

    public List<RetrievedFaq> search(String query, List<FaqEntry> faqs, int limit) {
        if (query == null || query.isBlank() || faqs == null || faqs.isEmpty() || limit <= 0 || store == null) {
            return List.of();
        }

        Map<String, FaqEntry> faqById = faqs.stream()
                .filter(faq -> faq != null && faq.id() != null)
                .collect(Collectors.toMap(FaqEntry::id, f -> f, (first, duplicate) -> first));

        Embedding queryEmbedding = embeddingModel.embed(query).content();
        if (queryEmbedding == null) {
            return List.of();
        }
        int oversample = limit * 3;
        List<EmbeddingMatch<TextSegment>> matches = store.findRelevant(queryEmbedding, oversample);

        return matches.stream()
                .map(match -> {
                    String id = match.embedded().metadata().getString("id");
                    FaqEntry faq = faqById.get(id);
                    return faq != null ? new RetrievedFaq(faq, match.score()) : null;
                })
                .filter(rf -> rf != null && rf.score() > 0.0d)
                .sorted((left, right) -> Double.compare(right.score(), left.score()))
                .limit(limit)
                .toList();
    }

    private boolean indexFaq(InMemoryEmbeddingStore<TextSegment> targetStore, FaqEntry faq) {
        String primaryText = faq.question() + "\n" + faq.answer();
        if (addEmbedding(targetStore, faq, primaryText)) {
            return true;
        }

        String fallbackText = faq.question() + "\n" + String.join(" ", faq.keywords());
        if (addEmbedding(targetStore, faq, fallbackText)) {
            log.warn("Indexed FAQ {} with question/keywords after full-text embedding failed.", faq.id());
            return true;
        }

        log.warn("Skipping FAQ {} because embedding failed for both full text and fallback text.", faq.id());
        return false;
    }

    private boolean addEmbedding(InMemoryEmbeddingStore<TextSegment> targetStore, FaqEntry faq, String text) {
        try {
            TextSegment segment = TextSegment.from(text, Metadata.from("id", faq.id()));
            Embedding embedding = embeddingModel.embed(segment).content();
            targetStore.add(embedding, segment);
            return true;
        } catch (Exception exception) {
            log.warn("Embedding failed for FAQ {}: {}", faq.id(), exception.getClass().getSimpleName());
            return false;
        }
    }
}
