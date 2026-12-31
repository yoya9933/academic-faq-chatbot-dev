package edu.ncku.faqchatbot.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Hands the page its scenario as a plain script, so auto-route.js can apply it before the first question. */
@RestController
public class ScenarioController {

    private record View(String id, Scenario.Page page, List<Scenario.Office> offices) {
    }

    private final String script;

    public ScenarioController(ObjectMapper objectMapper, Scenario scenario) throws JsonProcessingException {
        this.script = "window.SCENARIO = %s;\n".formatted(objectMapper.writeValueAsString(
                new View(scenario.id(), scenario.page(), scenario.offices())));
    }

    @GetMapping(value = "/scenario.js", produces = "text/javascript;charset=UTF-8")
    public String script() {
        return script;
    }
}
