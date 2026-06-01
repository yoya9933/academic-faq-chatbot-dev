package edu.ncku.faqchatbot.config;

import edu.ncku.faqchatbot.service.OllamaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class OllamaStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OllamaStartupRunner.class);

    private final OllamaService ollamaService;

    public OllamaStartupRunner(OllamaService ollamaService) {
        this.ollamaService = ollamaService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!ollamaService.isReachable()) {
            log.warn("Skipping Ollama warm-up because the health check failed.");
            return;
        }

        ollamaService.warmUp();
    }
}
