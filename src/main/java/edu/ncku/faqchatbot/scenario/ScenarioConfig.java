package edu.ncku.faqchatbot.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ScenarioConfig {

    @Bean
    public Scenario scenario(ObjectMapper objectMapper, @Value("${chatbot.scenario:campus}") String id) {
        return Scenario.load(objectMapper, id);
    }

    @Bean
    public Scenario.Wording wording(ObjectMapper objectMapper) {
        return Scenario.read(objectMapper, "scenarios/wording.json", Scenario.Wording.class);
    }
}
