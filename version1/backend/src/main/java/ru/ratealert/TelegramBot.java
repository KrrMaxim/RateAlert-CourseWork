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
                📊 *RateAlert Bot*

                Команды:
                /start или /help — показать эту справку
                /subscribe USD 90 above — подписаться на курс USD выше 90
                /subscribe EUR 80 below — подписаться на курс EUR ниже 80
                /list — показать мои подписки
                /unsubscribe 1 — удалить подписку с id=1

                Направления:
                above — курс поднимется выше порога
                below — курс упадёт ниже порога
                """;
        sendMessage(chatId, help);
    }

    private void handleSubscribe(long chatId, String text) {
        // Формат: /subscribe USD 90 above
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

        // Проверяем, существует ли валюта
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM currencies WHERE code = ?", Integer.class, code);
        if (count == null || count == 0) {
            sendMessage(chatId, "❌ Валюта " + code + " не найдена. Сначала загрузите курсы ЦБ.");
            return;
        }

        // Создаём подписку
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