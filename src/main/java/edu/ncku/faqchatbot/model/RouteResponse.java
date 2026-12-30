package edu.ncku.faqchatbot.model;

import java.util.List;

public record RouteResponse(Decision decision, List<Candidate> candidates) {

    // AUTO: exactly one candidate. ASK: the student picks one. NONE: no office has evidence.
    public enum Decision { AUTO, ASK, NONE }

    // question is the closest FAQ title, shown as a hint when the student has to choose.
    public record Candidate(String source, String question) {
    }
}
