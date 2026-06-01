package edu.ncku.faqchatbot.model;

import java.util.List;

public record ChatResponse(String reply, List<SourceReference> sources, String retrievalMethod) {
}
