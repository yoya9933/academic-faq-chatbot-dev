package edu.ncku.faqchatbot.model;

import java.util.List;

public record FaqEntry(String id, String source, String question, String answer, List<String> keywords, List<Link> links) {
}
