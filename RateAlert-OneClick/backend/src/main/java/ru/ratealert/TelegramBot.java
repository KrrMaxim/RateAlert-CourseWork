package ru.ratealert;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Locale;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Component
public class TelegramBot extends TelegramLongPollingBot {
    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);
    private final JdbcTemplate jdbc;
    private final String username;

    public TelegramBot(
            @Value("${telegram.bot.token:}") String token,
            @Value("${telegram.bot.username:}") String username,
            JdbcTemplate jdbc) {
        super(token);
        this.username = username;
        this.jdbc = jdbc;
    }

    @Override
    public String getBotUsername() {
        return username;
    }

    @Override
    public void onUpdateReceived(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }

        long chatId = update.getMessage().getChatId();
        String text = update.getMessage().getText().trim();

        try {
            if (text.equals("/start") || text.equals("/help")) {
                sendHelp(chatId);
            } else if (text.startsWith("/subscribe ")) {
                handleSubscribe(chatId, text);
            } else if (text.equals("/list")) {
                showSubscriptions(chatId);
            } else if (text.startsWith("/unsubscribe ")) {
                handleUnsubscribe(chatId, text);
            } else if (text.equals("/rate") || text.startsWith("/rate ")) {
                handleRate(chatId, text);
            } else if (text.equals("/history") || text.startsWith("/history ")) {
                handleHistory(chatId, text);
            } else {
                sendMessage(chatId, "Неизвестная команда. Напиши /help для списка команд.");
            }
        } catch (Exception e) {
            log.error("Ошибка обработки команды от {}: {}", chatId, e.getMessage());
            sendMessage(chatId, "Произошла ошибка при обработке команды.");
        }
    }

    private void sendHelp(long chatId) {
        String help = """
            📊 RateAlert Bot

            Курсы:
            /rate USD — курс доллара в рублях
            /rate USD EUR — курс доллара в евро
            /history USD — динамика за 7 дней
            /history USD 30 — динамика за 30 дней (до 365)

            Уведомления (пороги в рублях):
            /subscribe USD 90 above — сообщить, когда USD будет 90 или выше
            /subscribe EUR 80 below — сообщить, когда EUR будет 80 или ниже
            /list — мои подписки
            /unsubscribe 1 — удалить подписку с ID 1

            /help — эта справка
            """;
        sendMessage(chatId, help);
    }

    private record Quote(BigDecimal value, LocalDate date) {
    }

    private void handleRate(long chatId, String text) {
        String[] parts = text.split("\\s+");
        if (parts.length < 2 || parts.length > 3) {
            sendMessage(chatId, "❌ Формат: /rate USD или /rate USD EUR");
            return;
        }

        String base = parts[1].toUpperCase(Locale.ROOT);
        String target = parts.length == 3 ? parts[2].toUpperCase(Locale.ROOT) : "RUB";
        if (base.equals(target)) {
            sendMessage(chatId, "❌ Укажите две разные валюты.");
            return;
        }

        Quote from = latest(base);
        Quote to = latest(target);
        if (from == null || to == null) {
            sendMessage(chatId, "❌ Валюта не найдена или курсы ещё не загружены.");
            return;
        }

        BigDecimal result = from.value().divide(to.value(), new MathContext(6));
        LocalDate date = from.date() == null
                || (to.date() != null && to.date().isBefore(from.date()))
                ? to.date() : from.date();

        sendMessage(chatId, "💱 1 " + base + " = " + result.toPlainString() + " " + target
                + "\nКурс ЦБ РФ на " + date);
    }

    private Quote latest(String code) {
        if (code.equals("RUB")) {
            return new Quote(BigDecimal.ONE, null);
        }
        return jdbc.query(
                "SELECT value, rate_date FROM rates WHERE code = ? ORDER BY rate_date DESC LIMIT 1",
                (rs, row) -> new Quote(rs.getBigDecimal("value"),
                        rs.getObject("rate_date", LocalDate.class)),
                code).stream().findFirst().orElse(null);
    }

    private void handleSubscribe(long chatId, String text) {
        String[] parts = text.split("\\s+");
        if (parts.length != 4) {
            sendMessage(chatId, "❌ Неверный формат. Пример: /subscribe USD 90 above");
            return;
        }

        String code = parts[1].toUpperCase();
        BigDecimal threshold;
        try {
            threshold = new BigDecimal(parts[2]);
        } catch (NumberFormatException e) {
            sendMessage(chatId, "❌ Порог должен быть числом.");
            return;
        }

        String direction = parts[3].toLowerCase();
        if (!direction.equals("above") && !direction.equals("below")) {
            sendMessage(chatId, "❌ Направление должно быть above или below.");
            return;
        }

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM currencies WHERE code = ?", Integer.class, code);
        if (count == null || count == 0) {
            sendMessage(chatId, "❌ Валюта " + code + " не найдена. Сначала загрузите курсы ЦБ.");
            return;
        }

        jdbc.update(
                "INSERT INTO subscriptions (code, threshold, direction, chat_id) VALUES (?, ?, ?, ?)",
                code, threshold, direction, chatId);

        sendMessage(chatId, "✅ Подписка создана: " + code + " " +
                (direction.equals("above") ? "выше" : "ниже") + " " + threshold);
    }

    private void showSubscriptions(long chatId) {
        List<Map<String, Object>> subs = jdbc.queryForList(
                "SELECT id, code, threshold, direction FROM subscriptions WHERE chat_id = ?", chatId);

        if (subs.isEmpty()) {
            sendMessage(chatId, "📋 У тебя нет активных подписок.");
            return;
        }

        StringBuilder sb = new StringBuilder("📋 Твои подписки:\n\n");
        for (Map<String, Object> sub : subs) {
            String direction = "above".equals(sub.get("direction")) ? "выше" : "ниже";
            sb.append("ID ").append(sub.get("id")).append(": ")
                    .append(sub.get("code")).append(" ").append(direction).append(" ")
                    .append(sub.get("threshold")).append("\n");
        }
        sendMessage(chatId, sb.toString());
    }

    private void handleUnsubscribe(long chatId, String text) {
        String[] parts = text.split("\\s+");
        if (parts.length != 2) {
            sendMessage(chatId, "❌ Формат: /unsubscribe <id>");
            return;
        }

        long id;
        try {
            id = Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            sendMessage(chatId, "❌ ID должен быть числом.");
            return;
        }

        int deleted = jdbc.update(
                "DELETE FROM subscriptions WHERE id = ? AND chat_id = ?", id, chatId);

        if (deleted == 0) {
            sendMessage(chatId, "❌ Подписка не найдена или не принадлежит тебе.");
        } else {
            sendMessage(chatId, "✅ Подписка удалена.");
        }
    }

    private record Point(LocalDate date, BigDecimal value) {
    }

    private void handleHistory(long chatId, String text) {
        String[] parts = text.split("\\s+");
        int days = 7;
        try {
            if (parts.length == 3) days = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            days = 0;
        }
        if (parts.length < 2 || parts.length > 3 || days < 1 || days > 365) {
            sendMessage(chatId, "❌ Формат: /history USD 30 (от 1 до 365 дней)");
            return;
        }

        String code = parts[1].toUpperCase();
        List<Point> points = jdbc.query(
                "SELECT rate_date, value FROM rates WHERE code = ? AND rate_date >= ? ORDER BY rate_date",
                (rs, row) -> new Point(rs.getObject("rate_date", LocalDate.class), rs.getBigDecimal("value")),
                code, LocalDate.now().minusDays(days));
        if (points.isEmpty()) {
            sendMessage(chatId, "❌ Нет данных по " + code + " за этот период.");
            return;
        }

        BigDecimal first = points.getFirst().value();
        BigDecimal last = points.getLast().value();
        BigDecimal min = points.stream().map(Point::value).min(BigDecimal::compareTo).get();
        BigDecimal max = points.stream().map(Point::value).max(BigDecimal::compareTo).get();
        BigDecimal percent = last.subtract(first).multiply(BigDecimal.valueOf(100))
                .divide(first, 2, RoundingMode.HALF_UP);

        var message = new StringBuilder(String.format(
                "📈 %s за %d дн.%nИзменение: %s%%%nМинимум: %.4f ₽%nМаксимум: %.4f ₽%n%nПоследние значения:%n",
                code, days, percent.toPlainString(), min, max));
        var format = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        for (Point point : points.subList(Math.max(0, points.size() - 10), points.size())) {
            message.append(String.format("%s: %.4f ₽%n", point.date().format(format), point.value()));
        }
        sendMessage(chatId, message.toString());
    }

    public void sendMessage(long chatId, String text) {
        try {
            SendMessage message = new SendMessage();
            message.setChatId(chatId);
            message.setText(text);
            execute(message);
        } catch (TelegramApiException e) {
            log.error("Ошибка отправки сообщения в {}: {}", chatId, e.getMessage());
        }
    }
}