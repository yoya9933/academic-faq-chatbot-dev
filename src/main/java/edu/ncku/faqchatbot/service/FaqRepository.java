package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.Link;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Component
public class FaqRepository {

    private static final Logger log = LoggerFactory.getLogger(FaqRepository.class);

    private final List<FaqEntry> faqs;

    public FaqRepository(ObjectMapper objectMapper) {
        this.faqs = loadFaqs(objectMapper);
    }

    public List<FaqEntry> findAll() {
        return faqs;
    }

    public List<FaqEntry> findBySource(String source) {
        if (source == null) {
            return List.of();
        }
        return faqs.stream()
                .filter(faq -> source.equals(faq.source()))
                .toList();
    }

    private List<FaqEntry> loadFaqs(ObjectMapper objectMapper) {
        List<FaqEntry> loadedFaqs = new ArrayList<>();
        loadedFaqs.addAll(loadFaqResource(objectMapper, "faqs.json"));
        loadedFaqs.addAll(loadFaqResource(objectMapper, "cid-acad-faqs.json"));
        loadedFaqs.addAll(loadFaqResource(objectMapper, "pe-acad-faqs.json"));
        loadedFaqs.addAll(loadFaqResource(objectMapper, "adms-acad-faqs.json"));
        return List.copyOf(normalizeEntries(loadedFaqs));
    }

    private List<FaqEntry> loadFaqResource(ObjectMapper objectMapper, String path) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            return List.of();
        }
        try (InputStream inputStream = resource.getInputStream()) {
            List<FaqEntry> entries = objectMapper.readValue(inputStream, new TypeReference<>() {
            });
            return entries == null ? List.of() : entries;
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to load FAQ dataset: " + path, exception);
        }
    }

    private List<FaqEntry> normalizeEntries(List<FaqEntry> entries) {
        List<FaqEntry> normalized = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (FaqEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (isBlank(entry.id()) || isBlank(entry.source()) || isBlank(entry.question()) || isBlank(entry.answer())) {
                log.warn("Skipping malformed FAQ entry id={}", entry.id());
                continue;
            }
            if (!seenIds.add(entry.id())) {
                log.warn("Skipping duplicate FAQ id={}", entry.id());
                continue;
            }
            List<String> keywords = entry.keywords() == null
                    ? List.of()
                    : entry.keywords().stream()
                            .filter(Objects::nonNull)
                            .filter(keyword -> !keyword.isBlank())
                            .toList();
            List<Link> links = entry.links() == null
                    ? List.of()
                    : entry.links().stream()
                            .filter(Objects::nonNull)
                            .filter(link -> !isBlank(link.url()))
                            .toList();
            normalized.add(new FaqEntry(
                    entry.id().strip(),
                    entry.source().strip(),
                    entry.question().strip(),
                    entry.answer().strip(),
                    keywords,
                    links
            ));
        }
        return normalized;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
