package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.model.ChatResponse;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.model.RouteResponse.Candidate;
import edu.ncku.faqchatbot.model.RouteResponse.Decision;
import edu.ncku.faqchatbot.scenario.Scenario;
import edu.ncku.faqchatbot.scenario.Scenario.Topic;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The same classes must work for a non-campus scenario with nothing but different files. */
class ScenarioSwitchTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Scenario hospital = Scenario.load(objectMapper, "hospital-sample");
    private final QuestionRules rules = new QuestionRules(hospital,
            Scenario.read(objectMapper, "scenarios/wording.json", Scenario.Wording.class));
    private final FaqRepository repository = new ScenarioFaqRepository(objectMapper, hospital);
    private final EmbeddingRetrievalService noEmbedding = mock(EmbeddingRetrievalService.class);
    private final ScenarioRelevanceGate gate = new ScenarioRelevanceGate(rules, noEmbedding);
    private final DepartmentRouter router = new DepartmentRouter(repository, new BM25Service(), gate, rules);
    private final OllamaService ollamaService = mock(OllamaService.class);

    @Test
    void shouldRouteWithinTheScenario() {
        assertThat(officeFor("領藥單不見了怎麼辦？")).isEqualTo("批價領藥");
        assertThat(officeFor("家人可以幫我拿病歷影本嗎？")).isEqualTo("病歷室");
    }

    @Test
    void shouldAskBackWithTheScenariosOwnTopics() {
        RouteResponse response = router.route("要帶什麼證件？");

        assertThat(response.decision()).isEqualTo(Decision.CLARIFY);
        assertThat(response.prompt()).isEqualTo("你要辦哪一件事？");
        assertThat(response.topics()).contains("掛號").doesNotContain("轉系");
    }

    @Test
    void everyTopicShouldLeadToAnOfficeThatHasRecordsOnIt() {
        for (Topic topic : hospital.topics()) {
            assertThat(officeFor(topic.label() + "：要帶什麼證件？")).isEqualTo(topic.office());
            assertThat(rules.sharesTopic(topic.terms().getFirst(), repository.findBySource(topic.office())))
                    .as(topic.label()).isTrue();
        }
    }

    @Test
    void shouldRefuseMedicalQuestionsWithTheScenariosWording() {
        assertThat(router.route("頭痛要吃什麼藥？").decision()).isEqualTo(Decision.NONE);

        ChatResponse response = chat().chat("頭痛要吃什麼藥？", "掛號櫃台");
        assertThat(response.reply()).contains("服務台").doesNotContain("系辦");
        verify(ollamaService, never()).generate(anyString());
    }

    @Test
    void shouldAnswerForOfficesTheCampusSystemDoesNotKnow() {
        when(ollamaService.generate(any())).thenReturn("請到批價櫃台補印。");

        ChatResponse response = chat().chat("領藥單不見了怎麼辦？", "批價領藥");

        assertThat(response.reply()).startsWith("請到批價櫃台補印。");
        assertThat(response.sources().getFirst().id()).isEqualTo("HS-05");
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(ollamaService).generate(prompt.capture());
        assertThat(prompt.getValue()).contains("hospital visitors").doesNotContain("university policy");
    }

    @Test
    void shouldNameTheProblemWhenAScenarioIsWrong() {
        assertThatThrownBy(() -> Scenario.load(objectMapper, "nope")).hasMessageContaining("scenarios/nope/scenario.json");
        assertThatThrownBy(() -> Scenario.load(objectMapper, "broken")).hasMessageContaining("掛號").hasMessageContaining("乙");
    }

    private String officeFor(String question) {
        RouteResponse response = router.route(question);
        assertThat(response.decision()).as(question).isEqualTo(Decision.AUTO);
        return response.candidates().stream().map(Candidate::source).findFirst().orElseThrow();
    }

    private GuidedChatService chat() {
        return new GuidedChatService(repository, new ScenarioRetrieval(new BM25Service(), noEmbedding, rules), gate,
                new ScenarioPromptService(hospital, gate), ollamaService, rules, hospital, Clock.systemUTC());
    }
}
