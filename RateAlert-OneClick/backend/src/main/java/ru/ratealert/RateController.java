package ru.ratealert;

import java.math.BigDecimal;
import java.time.LocalDate;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class RateController {
    private static final String LATEST = """
            SELECT code, name, rate_date, value
            FROM (
                SELECT r.code, c.name, r.rate_date, r.value,
                    ROW_NUMBER() OVER (PARTITION BY r.code ORDER BY r.rate_date DESC) AS position
                FROM rates r JOIN currencies c ON c.code = r.code
            ) ranked
            WHERE position = 1
            ORDER BY code
            """;
    private final JdbcTemplate jdbc;
    private final RateImport importer;

    RateController(JdbcTemplate jdbc, RateImport importer) {
        this.jdbc = jdbc;
        this.importer = importer;
    }

    @GetMapping("/rates")
    List<Map<String, Object>> rates() {
        return jdbc.queryForList(LATEST);
    }

    @GetMapping("/rates/{code}")
    Map<String, Object> rate(@PathVariable String code) {
        return jdbc.queryForList("SELECT * FROM (" + LATEST + ") latest WHERE code = ?",
                code.toUpperCase(Locale.ROOT)).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/rates/{code}/history")
    List<Map<String, Object>> history(@PathVariable String code,
            @RequestParam LocalDate from, @RequestParam LocalDate to) {
        if (from.isAfter(to) || from.plusYears(6).isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный диапазон дат");
        }
        return jdbc.queryForList("""
                SELECT rate_date, value FROM rates
                WHERE code = ? AND rate_date BETWEEN ? AND ? ORDER BY rate_date
                """, code.toUpperCase(Locale.ROOT), from, to);
    }

    @GetMapping("/notifications")
    List<Map<String, Object>> notifications(HttpSession session) {
        long userId = AccountController.requireAccount(session).id();
        return jdbc.queryForList("""
                SELECT n.id, n.subscription_id, n.code, n.rate_value, n.created_at
                FROM notifications n JOIN subscriptions s ON s.id = n.subscription_id
                WHERE s.user_id = ? ORDER BY n.id DESC LIMIT 100
                """, userId);
    }

    @PostMapping("/sync")
    Map<String, Integer> sync() {
        try {
            return Map.of("imported", importer.sync());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Импорт прерван", e);
        } catch (Exception e) {
            LoggerFactory.getLogger(RateController.class).error("Импорт курсов завершился ошибкой", e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Ошибка импорта курсов", e);
        }
    }

    @GetMapping("/subscriptions")
    List<Map<String, Object>> subscriptions(HttpSession session) {
        long userId = AccountController.requireAccount(session).id();
        return jdbc.queryForList("""
                SELECT s.id, s.code, s.threshold, s.direction, s.notified, s.chat_id, r.value,
                    CASE WHEN s.direction = 'above' THEN r.value >= s.threshold
                         ELSE r.value <= s.threshold END AS triggered
                FROM subscriptions s
                JOIN (
                """ + LATEST + """
                ) r ON r.code = s.code
                WHERE s.user_id = ? ORDER BY s.id
                """, userId);
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> add(@RequestBody Subscription input, HttpSession session) {
        var account = AccountController.requireAccount(session);
        if (input.code() == null || input.threshold() == null || input.threshold().signum() <= 0
                || !("above".equals(input.direction()) || "below".equals(input.direction()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Проверьте валюту и порог");
        }
        int inserted = jdbc.update("""
                INSERT INTO subscriptions (code, threshold, direction, email, user_id)
                SELECT code, ?, ?, ?, ? FROM currencies WHERE code = ?
                """, input.threshold(), input.direction(), account.email(), account.id(), input.code().toUpperCase(Locale.ROOT));
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неизвестная валюта");
        }
        return Map.of("created", true);
    }

    @DeleteMapping("/subscriptions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id, HttpSession session) {
        long userId = AccountController.requireAccount(session).id();
        jdbc.update("DELETE FROM subscriptions WHERE id = ? AND user_id = ?", id, userId);
    }

    record Subscription(String code, BigDecimal threshold, String direction) {}
}
