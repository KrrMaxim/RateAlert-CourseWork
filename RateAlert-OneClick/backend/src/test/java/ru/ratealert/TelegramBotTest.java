package ru.ratealert;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Chat;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TelegramBotTest {
    private static final long CHAT_ID = 42L;
    private static final String DELETE = "DELETE FROM subscriptions WHERE id = ? AND chat_id = ?";
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final List<SendMessage> replies = new ArrayList<>();
    private TelegramBot bot;

    @BeforeEach
    void stubTelegramTransport() throws Exception {
        bot = spy(new TelegramBot("test-token", "rate_test_bot", jdbc));
        doAnswer(call -> {
            replies.add(call.getArgument(0));
            return null;
        }).when(bot).execute(any(SendMessage.class));
    }

    @Test
    void ignoresUpdatesWithoutText() {
        bot.onUpdateReceived(new Update());
        send(null);

        assertTrue(replies.isEmpty());
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest
    @CsvSource({"/start, /subscribe", "/help, /history", "/unknown, Неизвестная команда"})
    void respondsToHelpAndUnknownCommands(String command, String expected) {
        send(command);

        assertReplyContains(expected);
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest
    @CsvSource({
        "/rate, Формат",
        "/rate USD USD, две разные валюты",
        "/history USD 366, от 1 до 365",
        "/history USD abc, от 1 до 365",
        "/subscribe USD, Неверный формат",
        "/subscribe USD x above, Порог должен быть числом",
        "/subscribe USD 90 sideways, Направление должно быть",
        "/unsubscribe 1 2, Формат",
        "/unsubscribe x, ID должен быть числом"
    })
    void rejectsMalformedCommandsWithoutUsingDatabase(String command, String expected) {
        send(command);

        assertReplyContains(expected);
        verifyNoInteractions(jdbc);
    }

    @Test
    void showsLatestQuoteInRublesByDefault() throws Exception {
        stubQuote("USD", "90", LocalDate.of(2026, 12, 12));

        send("/rate usd");

        assertReplyContains("1 USD = 90 RUB");
    }

    @Test
    void computesCrossRateUsingOlderQuoteDate() throws Exception {
        stubQuote("USD", "90", LocalDate.of(2026, 12, 12));
        stubQuote("EUR", "100", LocalDate.of(2026, 12, 11));

        send("/rate USD EUR");

        assertReplyContains("1 USD = 0.9 EUR", "2026-12-11");
    }

    @Test
    void reportsMissingQuote() {
        send("/rate ZZZ");

        assertReplyContains("Валюта не найдена");
    }

    @Test
    void computesHistoryChangeFromFirstAndLastQuotes() throws Exception {
        when(jdbc.query(startsWith("SELECT rate_date, value"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),
                eq("USD"), any(LocalDate.class))).thenAnswer(call -> {
            RowMapper<?> mapper = call.getArgument(1);
            return List.of(
                    mapper.mapRow(row("80", LocalDate.of(2026, 12, 10)), 0),
                    mapper.mapRow(row("100", LocalDate.of(2026, 12, 11)), 1));
        });

        send("/history usd 3");

        assertReplyContains("USD за 3 дн.", "25.00%", "11.12.2026");
    }

    @Test
    void reportsEmptyHistory() {
        send("/history ZZZ");

        assertReplyContains("Нет данных по ZZZ");
    }

    @ParameterizedTest
    @CsvSource({"ABOVE, выше", "BELOW, ниже"})
    void subscribesCurrentChatWithNormalizedInputs(String direction, String expected) {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("USD"))).thenReturn(1);

        send("/subscribe usd 90 " + direction);

        verify(jdbc).update(startsWith("INSERT INTO subscriptions"), eq("USD"),
                eq(new BigDecimal("90")), eq(direction.toLowerCase(java.util.Locale.ROOT)), eq(CHAT_ID));
        assertReplyContains("Подписка создана: USD " + expected);
    }

    @Test
    void refusesSubscriptionForUnknownCurrency() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("ZZZ"))).thenReturn(0);

        send("/subscribe ZZZ 90 above");

        assertReplyContains("Валюта ZZZ не найдена");
    }

    @Test
    void displaysSubscriptionsForCurrentChat() {
        when(jdbc.queryForList(contains("WHERE chat_id = ?"), eq(CHAT_ID))).thenReturn(List.of(
                Map.of("id", 1L, "code", "USD", "threshold", 90, "direction", "above"),
                Map.of("id", 2L, "code", "EUR", "threshold", 80, "direction", "below")));

        send("/list");

        assertReplyContains("ID 1: USD выше 90", "ID 2: EUR ниже 80");
    }

    @Test
    void displaysEmptySubscriptionList() {
        send("/list");

        assertReplyContains("нет активных подписок");
    }

    @ParameterizedTest
    @CsvSource({"1, Подписка удалена", "0, Подписка не найдена"})
    void deletesSubscriptionOnlyForCurrentChat(int deleted, String expected) {
        when(jdbc.update(DELETE, 7L, CHAT_ID)).thenReturn(deleted);

        send("/unsubscribe 7");

        verify(jdbc).update(DELETE, 7L, CHAT_ID);
        assertReplyContains(expected);
    }

    @Test
    void reportsUnexpectedErrorsToCurrentChat() {
        when(jdbc.queryForList(anyString(), eq(CHAT_ID))).thenThrow(new IllegalStateException("offline"));

        send("/list");

        assertReplyContains("Произошла ошибка");
    }

    private void send(String text) {
        Chat chat = new Chat();
        chat.setId(CHAT_ID);
        Message message = new Message();
        message.setChat(chat);
        message.setText(text);
        Update update = new Update();
        update.setMessage(message);
        bot.onUpdateReceived(update);
    }

    private void assertReplyContains(String... fragments) {
        assertEquals(1, replies.size());
        var reply = replies.getFirst();
        assertEquals(Long.toString(CHAT_ID), reply.getChatId());
        for (String fragment : fragments) {
            assertTrue(reply.getText().contains(fragment), reply.getText());
        }
    }

    private void stubQuote(String code, String value, LocalDate date) throws Exception {
        when(jdbc.query(startsWith("SELECT value, rate_date"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(code)))
                .thenAnswer(call -> {
                    RowMapper<?> mapper = call.getArgument(1);
                    return List.of(mapper.mapRow(row(value, date), 0));
                });
    }

    private ResultSet row(String value, LocalDate date) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getBigDecimal("value")).thenReturn(new BigDecimal(value));
        when(row.getObject("rate_date", LocalDate.class)).thenReturn(date);
        return row;
    }
}
