package ru.ratealert;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

@Component
public class BotStarter {
    private final TelegramBot bot;

    public BotStarter(TelegramBot bot) {
        this.bot = bot;
    }

    @PostConstruct
    public void start() throws TelegramApiException {
        if (bot.getBotToken() == null || bot.getBotToken().isBlank()
                || bot.getBotUsername() == null || bot.getBotUsername().isBlank()) {
            return;
        }
        TelegramBotsApi api = new TelegramBotsApi(DefaultBotSession.class);
        api.registerBot(bot);
    }
}