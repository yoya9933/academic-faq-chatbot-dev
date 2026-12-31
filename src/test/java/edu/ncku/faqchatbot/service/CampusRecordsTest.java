package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * faqs-split.json cuts the page summaries of three offices into one record per question. Nothing in it may be
 * written by us: every clause has to be found word for word in the original record it names.
 */
class CampusRecordsTest {

    // Contact details repeated from CID-003 and PE-006, site maps, and a copy of PE-001 to PE-004.
    private static final Set<String> LEFT_OUT = Set.of("CID-001", "CID-002", "CID-004", "CID-005", "CID-006",
            "PE-005", "PE-007", "PE-008", "PE-010");
    private static final String SIMPLIFIED = "组长专员负责总体业务规划课统维护转办学征";
    private static final String TRADITIONAL = "組長專員負責總體業務規劃課統維護轉辦學徵";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, FaqEntry> originals = Stream.of("cid-acad-faqs.json", "pe-acad-faqs.json", "adms-acad-faqs.json")
            .flatMap(file -> Arrays.stream(Scenario.read(objectMapper, file, FaqEntry[].class)))
            .collect(Collectors.toMap(FaqEntry::id, Function.identity()));
    private final List<FaqEntry> records =
            List.of(Scenario.read(objectMapper, "scenarios/campus/faqs-split.json", FaqEntry[].class));

    @Test
    void everyClauseShouldBeQuotedFromItsOriginalRecord() {
        for (FaqEntry record : records) {
            FaqEntry original = originals.get(pageId(record));
            assertThat(original).as(record.id()).isNotNull();
            assertThat(record.source()).as(record.id()).isEqualTo(original.source());
            assertThat(record.links()).as(record.id()).isEqualTo(original.links());
            for (String clause : record.answer().replaceFirst("^(相關服務|相關表單|承辦人)：", "").split("[；。]")) {
                assertThat(plain(original.answer())).as(record.id()).contains(plain(clause));
            }
        }
    }

    @Test
    void everyOriginalRecordShouldBeSplitOrLeftOutOnPurpose() {
        Set<String> covered = records.stream().map(CampusRecordsTest::pageId).collect(Collectors.toSet());
        assertThat(originals.keySet()).allMatch(id -> covered.contains(id) != LEFT_OUT.contains(id));
        assertThat(records).extracting(FaqEntry::id).doesNotHaveDuplicates();
    }

    @Test
    void recordsShouldBeShortEnoughToShowAsTheAnswer() {
        assertThat(records).allMatch(record -> record.answer().length() <= 300);
    }

    @Test
    void shouldAddSynonymsToKeywordsOnly() {
        ScenarioFaqRepository repository = new ScenarioFaqRepository(objectMapper, Scenario.load(objectMapper, "campus"));

        FaqEntry identity = repository.findAll().stream().filter(faq -> faq.id().equals("REG-Q10")).findFirst().orElseThrow();
        assertThat(identity.keywords()).contains("身分證");
        assertThat(identity.answer()).doesNotContain("身分證");
    }

    /** Copied web pages contain look-alikes such as 行 (U+FA08), which never match a typed question. */
    @Test
    void recordsShouldNotContainLookAlikeCharacters() {
        assertThat(records).allMatch(record -> (record.question() + record.answer() + record.keywords()).chars()
                .noneMatch(ch -> ch >= 0xF900 && ch <= 0xFAFF));
    }

    @Test
    void expiryDatesShouldPointToExistingRecords() {
        Scenario campus = Scenario.load(objectMapper, "campus");
        assertThat(campus.validUntil().keySet()).allMatch(originals::containsKey);
    }

    private static String pageId(FaqEntry record) {
        return record.id().split("\\.")[0];
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).chars()
                .filter(ch -> !Character.isWhitespace(ch) && !Character.isSpaceChar(ch))
                .map(ch -> SIMPLIFIED.indexOf(ch) < 0 ? ch : TRADITIONAL.charAt(SIMPLIFIED.indexOf(ch)))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString()
                .replace("、；", "、");
    }
}
