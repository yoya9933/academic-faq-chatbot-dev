package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import edu.ncku.faqchatbot.model.FaqEntry;
import edu.ncku.faqchatbot.model.RetrievedFaq;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Checks the JSON that actually leaves the program: a missing "think" went unnoticed with a mocked service. */
class ScenarioOllamaServiceTest {

    private HttpServer server;
    private volatile String received;
    private volatile int status = 200;
    private volatile String reply = "{\"response\":\" 可以。 \",\"done\":true}";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/generate", exchange -> {
            received = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void shouldTurnThinkingOffAndKeepEveryOtherSetting() throws Exception {
        assertThat(service("30m", 8192, 64).generate("問題")).isEqualTo("可以。");

        JsonNode request = new ObjectMapper().readTree(received);
        assertThat(request.path("think").isBoolean()).isTrue();
        assertThat(request.path("think").booleanValue()).isFalse();
        assertThat(request.path("stream").booleanValue()).isFalse();
        assertThat(request.path("model").asText()).isEqualTo("m");
        assertThat(request.path("prompt").asText()).isEqualTo("問題");
        assertThat(request.path("keep_alive").asText()).isEqualTo("30m");
        assertThat(request.path("options").toString()).contains("\"num_ctx\":8192", "\"num_batch\":64",
                "\"num_predict\":256", "\"temperature\":0");
    }

    @Test
    void shouldLeaveOutSettingsThatAreNotConfigured() {
        service("", 0, 0).generate("問題");
        assertThat(received).doesNotContain("keep_alive").doesNotContain("num_ctx").doesNotContain("num_batch");
    }

    @Test
    void shouldTurnThinkingOffDuringWarmUpToo() {
        assertThat(service("", 0, 0).warmUp()).isTrue();
        assertThat(received).contains("\"think\":false", "\"num_predict\":8");
    }

    @Test
    void shouldReportThatTheModelHasNoAnswerInsteadOfFailing() {
        reply = "{\"response\":\"\",\"done\":true}";
        assertThat(service("", 0, 0).generate("問題")).isEqualTo(ScenarioOllamaService.NO_MODEL_ANSWER);
        reply = "{\"response\":\"不確定，請聯絡系辦\",\"done\":true}";
        assertThat(service("", 0, 0).generate("問題")).isEqualTo(ScenarioOllamaService.NO_MODEL_ANSWER);

        status = 404;
        reply = "{\"error\":\"model 'm' not found\"}";
        assertThat(service("", 0, 0).generate("問題")).isEqualTo(ScenarioOllamaService.NO_MODEL_ANSWER);
        assertThat(service("", 0, 0).warmUp()).isFalse();
    }

    @Test
    void shouldNotCallTheModelWhenOneRecordIsTheAnswer() {
        FaqEntry faq = new FaqEntry("REG-Q1", "註冊組", "如何繳交學雜費？", "請至入口網列印。", List.of("學雜費"), List.of());
        String prompt = new ScenarioPromptService(Scenario.load(new ObjectMapper(), "campus"),
                new ScenarioRelevanceGate(DepartmentRouterTest.campusRules(), mock(EmbeddingRetrievalService.class)))
                .buildPrompt("學雜費怎麼繳？", List.of(new RetrievedFaq(faq, 1.0d)));

        assertThat(service("", 0, 0).generate(prompt)).isEqualTo("請至入口網列印。");
        assertThat(received).isNull();
    }

    @Test
    void shouldNotCallTheModelWithRecordsThatShareNoWordingWithTheQuestion() {
        FaqEntry faq = new FaqEntry("REG-Q1", "註冊組", "如何繳交學雜費？", "請至入口網列印。", List.of("學雜費"), List.of());
        RetrievedFaq match = new RetrievedFaq(faq, 0.9d);
        String prompt = new ScenarioPromptService(Scenario.load(new ObjectMapper(), "campus"),
                new ScenarioRelevanceGate(DepartmentRouterTest.campusRules(), mock(EmbeddingRetrievalService.class)))
                .buildPrompt("晚餐吃什麼好？", List.of(match, match));

        assertThat(service("", 0, 0).generate(prompt)).startsWith(ScenarioPromptService.UNSURE).contains("請至入口網列印。");
        assertThat(received).isNull();
    }

    private ScenarioOllamaService service(String keepAlive, int contextLength, int batchSize) {
        return new ScenarioOllamaService(new RestTemplate(), "http://localhost:" + server.getAddress().getPort(),
                "m", 256, keepAlive, contextLength, batchSize);
    }
}
