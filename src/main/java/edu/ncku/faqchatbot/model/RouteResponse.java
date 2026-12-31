package edu.ncku.faqchatbot.model;

import java.util.List;

public record RouteResponse(Decision decision, List<Candidate> candidates, String prompt, List<String> topics) {

    // AUTO: exactly one candidate. ASK: the student picks one. NONE: no office has evidence.
    // CLARIFY: the question names no topic; show prompt and let the student pick one of topics.
    public enum Decision { AUTO, ASK, NONE, CLARIFY }

    // question is the closest FAQ title, shown as a hint when the student has to choose.
    public record Candidate(String source, String question) {
    }

    public RouteResponse(Decision decision, List<Candidate> candidates) {
        this(decision, candidates, "", List.of());
    }

    public static RouteResponse clarify(String prompt, List<String> topics) {
        return new RouteResponse(Decision.CLARIFY, List.of(), prompt, topics);
    }
}
