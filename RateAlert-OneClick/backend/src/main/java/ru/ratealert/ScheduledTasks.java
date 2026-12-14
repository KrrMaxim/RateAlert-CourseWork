package ru.ratealert;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ScheduledTasks {
    private static final Logger log = LoggerFactory.getLogger(ScheduledTasks.class);

    private final RateImport rateImport;
    private final boolean autoSyncEnabled;

    public ScheduledTasks(
            RateImport rateImport,
            @Value("${ratealert.auto-sync.enabled:false}") boolean autoSyncEnabled) {
        this.rateImport = rateImport;
        this.autoSyncEnabled = autoSyncEnabled;
    }

    @Scheduled(cron = "${ratealert.auto-sync.cron:0 0 18 * * *}", zone = "Europe/Moscow")
    public void autoSync() {
        if (!autoSyncEnabled) {
            return;
        }
        log.info("Запуск автоматической синхронизации курсов...");
        try {
            int count = rateImport.sync();
            log.info("Автоматическая синхронизация завершена, загружено валют: {}", count);
        } catch (Exception e) {
            log.error("Ошибка автоматической синхронизации: {}", e.getMessage());
        }
    }
}