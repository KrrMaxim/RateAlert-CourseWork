package ru.ratealert;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ratealert.history-on-startup", havingValue = "true")
class HistoryLoader {
    private final RateImport importer;

    HistoryLoader(RateImport importer) {
        this.importer = importer;
    }

    @EventListener(ApplicationReadyEvent.class)
    void load() {
        var log = LoggerFactory.getLogger(HistoryLoader.class);
        try {
            importer.sync();
            importer.loadHistory(2192);
            log.info("История курсов загружена");
        } catch (Exception e) {
            log.warn("Не удалось загрузить историю: {}", e.getMessage());
        }
    }
}