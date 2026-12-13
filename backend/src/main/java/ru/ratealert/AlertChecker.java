package ru.ratealert;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
public class AlertChecker {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final TelegramNotifier notifier;

    public AlertChecker(JdbcTemplate jdbc, TransactionTemplate transaction, TelegramNotifier notifier) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.notifier = notifier;
    }

    public void check() {
        String sql = """
                SELECT s.id, s.code, s.threshold, s.direction, r.value, s.notified, s.chat_id
                FROM subscriptions s
                JOIN (
                    SELECT code, value, ROW_NUMBER() OVER (PARTITION BY code ORDER BY rate_date DESC) as pos
                    FROM rates
                ) r ON s.code = r.code AND r.pos = 1
                """;

        List<Map<String, Object>> subs = jdbc.queryForList(sql);

        transaction.executeWithoutResult(status -> {
            for (Map<String, Object> sub : subs) {
                long id = ((Number) sub.get("id")).longValue();
                BigDecimal threshold = (BigDecimal) sub.get("threshold");
                BigDecimal value = (BigDecimal) sub.get("value");
                String direction = (String) sub.get("direction");
                boolean notified = (boolean) sub.get("notified");
                String code = (String) sub.get("code");
                long chatId = ((Number) sub.get("chat_id")).longValue();

                boolean triggered = "above".equals(direction)
                        ? value.compareTo(threshold) >= 0
                        : value.compareTo(threshold) <= 0;

                if (triggered && !notified) {
                    String limitText = "above".equals(direction) ? "поднялся выше" : "упал ниже";
                    String msg = String.format("🚨 Курс %s %s порога! Текущий: %.4f (Порог: %.4f)",
                            code, limitText, value, threshold);
                    notifier.send(msg, chatId);
                    jdbc.update("UPDATE subscriptions SET notified = true WHERE id = ?", id);
                } else if (!triggered && notified) {
                    jdbc.update("UPDATE subscriptions SET notified = false WHERE id = ?", id);
                }
            }
        });
    }
}