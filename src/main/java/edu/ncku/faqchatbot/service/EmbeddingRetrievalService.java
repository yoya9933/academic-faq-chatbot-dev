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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class EmbeddingRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingRetrievalService.class);

    private final FaqRepository faqRepository;
    private final OllamaEmbeddingModel embeddingModel;
    private InMemoryEmbeddingStore<TextSegment> store;
    private boolean available = false;

    public EmbeddingRetrievalService(
            FaqRepository faqRepository,
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.embedding-model}") String embeddingModelName
    ) {
        this.faqRepository = faqRepository;
        this.embeddingModel = OllamaEmbeddingModel.builder()
                .baseUrl(baseUrl)
                .modelName(embeddingModelName)
                .build();
    }

    @PostConstruct
    void index() {
        store = new InMemoryEmbeddingStore<>();
        List<FaqEntry> faqs = faqRepository.findAll();
        int indexedCount = 0;

        for (FaqEntry faq : faqs) {
            if (indexFaq(faq)) {
                indexedCount++;
            }
        }

        available = indexedCount > 0;
        if (available) {
            log.info("Embedding index built with {}/{} FAQs", indexedCount, faqs.size());
        } else {
            log.warn("Embedding model unavailable, falling back to BM25 only.");
        }
    }

    public boolean isAvailable() {
        return available;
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

    private boolean indexFaq(FaqEntry faq) {
        String primaryText = faq.question() + "\n" + faq.answer();
        if (addEmbedding(faq, primaryText)) {
            return true;
        }

        String fallbackText = faq.question() + "\n" + String.join(" ", faq.keywords());
        if (addEmbedding(faq, fallbackText)) {
            log.warn("Indexed FAQ {} with question/keywords after full-text embedding failed.", faq.id());
            return true;
        }

        log.warn("Skipping FAQ {} because embedding failed for both full text and fallback text.", faq.id());
        return false;
    }

    private boolean addEmbedding(FaqEntry faq, String text) {
        try {
            TextSegment segment = TextSegment.from(text, Metadata.from("id", faq.id()));
            Embedding embedding = embeddingModel.embed(segment).content();
            store.add(embedding, segment);
            return true;
        } catch (Exception exception) {
            log.warn("Embedding failed for FAQ {}: {}", faq.id(), exception.getMessage());
            return false;
        }
    }
}
