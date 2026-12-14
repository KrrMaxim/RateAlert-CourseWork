package ru.ratealert;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.util.Map;

@Service
public class TelegramNotifier {
    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);
    private final RestClient restClient;
    private final String token;

    @Autowired
    public TelegramNotifier(@Value("${telegram.bot.token:}") String token) {
        this(token, RestClient.builder().build());
    }

    TelegramNotifier(String token, RestClient restClient) {
        this.token = token;
        this.restClient = restClient;
    }

    public void send(String message, long chatId) {
        if (chatId <= 0) {
            log.warn("Пропущен алерт для chat_id={} (подписка из веба без чата): {}", chatId, message);
            return;
        }

        if (token == null || token.isBlank()) {
            log.warn("Telegram не настроен. Сообщение: {}", message);
            return;
        }
        try {
            String url = "https://api.telegram.org/bot" + token + "/sendMessage";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", chatId, "text", message))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Алерт отправлен в чат {}", chatId);
        } catch (Exception e) {
            log.error("Ошибка отправки в чат {}: {}", chatId, e.getMessage());
        }
    }

}