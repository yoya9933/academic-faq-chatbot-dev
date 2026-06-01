package edu.ncku.faqchatbot.controller;

import edu.ncku.faqchatbot.service.OllamaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/health")
public class HealthController {

    private final OllamaService ollamaService;

    public HealthController(OllamaService ollamaService) {
        this.ollamaService = ollamaService;
    }

    @GetMapping("/ollama")
    public ResponseEntity<Map<String, Object>> ollama() {
        boolean reachable = ollamaService.isReachable();
        HttpStatus status = reachable ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;

        return ResponseEntity.status(status).body(Map.of(
                "service", "ollama",
                "reachable", reachable,
                "baseUrl", ollamaService.getBaseUrl(),
                "model", ollamaService.getModel()
        ));
    }
}
