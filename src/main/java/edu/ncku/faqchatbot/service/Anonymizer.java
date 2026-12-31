package edu.ncku.faqchatbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import edu.ncku.faqchatbot.scenario.Scenario;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Removes whatever identifies the school from text. Rules come from the scenario's anonymizeFiles and run in order. */
@Component
public class Anonymizer {

    public record Replacement(String find, String with) {
    }

    public record Config(List<Replacement> replacements, Map<String, String> requestAliases) {
    }

    private record Rule(Pattern find, String with) {
    }

    private final ObjectMapper objectMapper;
    private final List<Rule> rules;
    private final Map<String, String> requestAliases;

    public Anonymizer(ObjectMapper objectMapper, Scenario scenario) {
        this.objectMapper = objectMapper;
        List<Config> configs = scenario.anonymizeFiles().stream()
                .map(file -> Scenario.read(objectMapper, file, Config.class))
                .toList();
        this.rules = configs.stream()
                .flatMap(config -> config.replacements().stream())
                .map(rule -> new Rule(Pattern.compile(rule.find()), rule.with()))
                .toList();
        this.requestAliases = new HashMap<>();
        configs.forEach(config -> requestAliases.putAll(config.requestAliases()));
    }

    public String text(String value) {
        String result = value;
        for (Rule rule : rules) {
            result = rule.find().matcher(result).replaceAll(rule.with());
        }
        return result;
    }

    /** Works on parsed string values, so a rule can never break the JSON itself. */
    public String json(String value) throws IOException {
        return objectMapper.writeValueAsString(anonymize(objectMapper.readTree(value)));
    }

    /** The page shows aliases, so an alias sent back by the page is mapped to the real office name. */
    public String restoreAliases(String requestBody) {
        String result = requestBody;
        for (Map.Entry<String, String> alias : requestAliases.entrySet()) {
            result = result.replace(alias.getKey(), alias.getValue());
        }
        return result;
    }

    private JsonNode anonymize(JsonNode node) {
        if (node.isTextual()) {
            return TextNode.valueOf(text(node.textValue()));
        }
        if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                array.set(i, anonymize(array.get(i)));
            }
        } else if (node instanceof ObjectNode object) {
            object.properties().forEach(field -> field.setValue(anonymize(field.getValue())));
        }
        return node;
    }
}
