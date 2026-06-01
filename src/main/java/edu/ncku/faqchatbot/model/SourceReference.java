package edu.ncku.faqchatbot.model;

import java.util.List;

public record SourceReference(String id, String question, String answer, double score, List<Link> links) {
}
