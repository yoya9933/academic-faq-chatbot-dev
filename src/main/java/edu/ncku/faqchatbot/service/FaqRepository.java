package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.FaqEntry;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

@Component
public class FaqRepository {

    private final List<FaqEntry> faqs;

    public FaqRepository(ObjectMapper objectMapper) {
        this.faqs = loadFaqs(objectMapper);
    }

    public List<FaqEntry> findAll() {
        return faqs;
    }

    public List<FaqEntry> findBySource(String source) {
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
        return List.copyOf(loadedFaqs);
    }

    private List<FaqEntry> loadFaqResource(ObjectMapper objectMapper, String path) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            return List.of();
        }
        try (InputStream inputStream = resource.getInputStream()) {
            return objectMapper.readValue(inputStream, new TypeReference<>() {
            });
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to load FAQ dataset: " + path, exception);
        }
    }
}
