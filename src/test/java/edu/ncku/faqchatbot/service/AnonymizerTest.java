package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class AnonymizerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Anonymizer anonymizer = new Anonymizer(objectMapper, Scenario.load(objectMapper, "campus"));

    @Test
    void shouldRemoveSchoolContactAndStaffDetails() {
        String result = anonymizer.text("NCKU成功大學-教務處，電話：(06)275-7575 分機50150，傳真：(06)2766411；"
                + "em50150@email.ncku.edu.tw；701台南市東區大學路1號（光復校區雲平大樓西棟2樓）；沈小姐；"
                + "https://cid-acad.ncku.edu.tw/p/1.php");

        assertThat(result)
                .doesNotContain("成功大學", "NCKU", "ncku", "275", "2766411", "50150", "台南", "大學路", "雲平", "沈小姐")
                .contains("本校-教務處");
    }

    @Test
    void shouldNotBreakWordsThatMerelyContainTheShortName() {
        assertThat(anonymizer.text("修完成大學部課程")).isEqualTo("修完成大學部課程");
    }

    @Test
    void shouldKeepJsonValid() throws IOException {
        JsonNode result = objectMapper.readTree(
                anonymizer.json("{\"reply\":\"洽\\nem50150@email.ncku.edu.tw\",\"score\":1.5,\"sources\":[{\"q\":\"成大\"}]}"));

        assertThat(result.get("reply").textValue()).isEqualTo("洽\n（信箱已隱藏）");
        assertThat(result.get("score").doubleValue()).isEqualTo(1.5d);
        assertThat(result.get("sources").get(0).get("q").textValue()).isEqualTo("本校");
    }

    @Test
    void shouldMapTheOfficeAliasBackAndForth() {
        String shown = anonymizer.text("彈性學制辦公室");

        assertThat(shown).isNotEqualTo("彈性學制辦公室");
        assertThat(anonymizer.restoreAliases("{\"source\":\"" + shown + "\"}")).isEqualTo("{\"source\":\"彈性學制辦公室\"}");
    }
}
