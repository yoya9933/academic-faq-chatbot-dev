package edu.ncku.faqchatbot;

import edu.ncku.faqchatbot.service.ChatService;
import edu.ncku.faqchatbot.service.GuidedChatService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts the real application without any model: the wiring has to work, and so do answers from the records. */
@SpringBootTest(properties = {
        "ollama.base-url=http://localhost:9",   // nothing listens here
        "ollama.embedding-model=none",
        "intent-service.url="
})
class ApplicationStartsTest {

    @Autowired
    private ChatService chatService;

    @Test
    void shouldAnswerFromTheRecordsWhenNoModelIsRunning() {
        assertThat(chatService).isInstanceOf(GuidedChatService.class);
        assertThat(chatService.chat("在學證明怎麼申請？", "註冊組").reply()).contains("投幣機");
    }
}
