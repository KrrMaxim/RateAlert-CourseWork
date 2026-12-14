package ru.ratealert;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StartupTest {
    @Test
    void mainConfiguresAndStartsSpringApplication() {
        String[] args = {"--server.port=0"};
        try (var applications = mockConstruction(SpringApplication.class, (application, context) -> {
            assertArrayEquals(new Class<?>[]{BackendApplication.class},
                    (Class<?>[]) context.arguments().getFirst());
        })) {
            BackendApplication.main(args);

            assertEquals(1, applications.constructed().size());
            var application = applications.constructed().getFirst();
            var ordered = inOrder(application);
            ordered.verify(application).setHeadless(false);
            ordered.verify(application).run(args);
        }
    }

    @Test
    void registersBotWithDefaultSession() throws TelegramApiException {
        var bot = configuredBot();
        try (var apis = mockConstruction(TelegramBotsApi.class, (api, context) ->
                assertEquals(DefaultBotSession.class, context.arguments().getFirst()))) {
            new BotStarter(bot).start();

            assertEquals(1, apis.constructed().size());
            verify(apis.constructed().getFirst()).registerBot(bot);
        }
    }

    @Test
    void propagatesTelegramRegistrationError() {
        var bot = configuredBot();
        var failure = new TelegramApiException("test registration failure");
        try (var apis = mockConstruction(TelegramBotsApi.class, (api, context) ->
                when(api.registerBot(bot)).thenThrow(failure))) {
            assertSame(failure, assertThrows(TelegramApiException.class, () -> new BotStarter(bot).start()));
        }
    }
    @Test
    void skipsRegistrationWhenTelegramIsNotConfigured() throws TelegramApiException {
        var bot = mock(TelegramBot.class);
        try (var apis = mockConstruction(TelegramBotsApi.class)) {
            new BotStarter(bot).start();
            assertTrue(apis.constructed().isEmpty());
        }
    }

    private TelegramBot configuredBot() {
        var bot = mock(TelegramBot.class);
        when(bot.getBotToken()).thenReturn("test-token");
        when(bot.getBotUsername()).thenReturn("rate_test_bot");
        return bot;
    }
}
