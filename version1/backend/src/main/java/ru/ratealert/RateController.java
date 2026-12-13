package ru.ratealert;

import java.math.BigDecimal;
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
    List<Map<String, Object>> subscriptions() {
        return jdbc.queryForList("""
                SELECT s.*, r.value,
                    CASE WHEN s.direction = 'above' THEN r.value >= s.threshold
                         ELSE r.value <= s.threshold END AS triggered
                FROM subscriptions s
                JOIN (
                """ + LATEST + """
                ) r ON r.code = s.code
                ORDER BY s.id
                """);
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> add(@RequestBody Subscription input) {
        if (input.code() == null || input.threshold() == null || input.threshold().signum() <= 0
                || !("above".equals(input.direction()) || "below".equals(input.direction()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Проверьте валюту и порог");
        }
        long chatId = input.chatId() != null ? input.chatId() : 0;
        int inserted = jdbc.update("""
                INSERT INTO subscriptions (code, threshold, direction, chat_id)
                SELECT code, ?, ?, ? FROM currencies WHERE code = ?
                """, input.threshold(), input.direction(), chatId, input.code().toUpperCase(Locale.ROOT));
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неизвестная валюта");
        }
        return Map.of("created", true);
    }

    @DeleteMapping("/subscriptions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        jdbc.update("DELETE FROM subscriptions WHERE id = ?", id);
    }

    record Subscription(String code, BigDecimal threshold, String direction, Long chatId) {
    }
}
