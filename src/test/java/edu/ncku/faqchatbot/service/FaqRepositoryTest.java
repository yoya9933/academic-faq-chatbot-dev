package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.FaqEntry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class FaqRepositoryTest {

    private final FaqRepository repository = new FaqRepository(new ObjectMapper());

    @Test
    void shouldLoadAllDatasetsWithUniqueIdsAndValidFields() {
        List<FaqEntry> faqs = repository.findAll();

        assertThat(faqs).hasSize(137);
        assertThat(faqs).allSatisfy(faq -> {
            assertThat(faq.id()).isNotBlank();
            assertThat(faq.source()).isNotBlank();
            assertThat(faq.question()).isNotBlank();
            assertThat(faq.answer()).isNotBlank();
            assertThat(faq.keywords()).isNotNull();
            assertThat(faq.links()).isNotNull();
        });
        Set<String> ids = faqs.stream().map(FaqEntry::id).collect(Collectors.toSet());
        assertThat(ids).hasSize(faqs.size());
    }

    @Test
    void shouldOnlyContainKnownSourcesAndSafeHttpLinks() {
        Set<String> knownSources = Set.of("彈性學制辦公室", "註冊組", "課務組", "體育室", "綜合業務組");

        assertThat(repository.findAll())
                .extracting(FaqEntry::source)
                .allMatch(knownSources::contains);
        assertThat(repository.findAll())
                .flatExtracting(FaqEntry::links)
                .allSatisfy(link -> assertThat(link.url()).matches("^https?://\\S+$"));
    }

    @Test
    void shouldFilterBySourceSafely() {
        assertThat(repository.findBySource(null)).isEmpty();
        assertThat(repository.findBySource("")).isEmpty();
        assertThat(repository.findBySource("不存在")).isEmpty();
        assertThat(repository.findBySource("註冊組")).allMatch(faq -> "註冊組".equals(faq.source()));
    }
}
