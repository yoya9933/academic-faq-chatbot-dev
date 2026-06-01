package edu.ncku.faqchatbot.model;

import java.util.Map;

public class IntentResponse {

    private String intent;
    private Map<String, Object> entities;
    private String explanation;

    public IntentResponse() {
    }

    public IntentResponse(String intent, Map<String, Object> entities, String explanation) {
        this.intent = intent;
        this.entities = entities;
        this.explanation = explanation;
    }

    public String getIntent() {
        return intent;
    }

    public void setIntent(String intent) {
        this.intent = intent;
    }

    public Map<String, Object> getEntities() {
        return entities;
    }

    public void setEntities(Map<String, Object> entities) {
        this.entities = entities;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }
}
