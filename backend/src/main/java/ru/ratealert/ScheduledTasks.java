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
    private final AlertChecker alertChecker;
    private final boolean autoSyncEnabled;

    public ScheduledTasks(
            RateImport rateImport,
            AlertChecker alertChecker,
            @Value("${ratealert.auto-sync.enabled:false}") boolean autoSyncEnabled) {
        this.rateImport = rateImport;
        this.alertChecker = alertChecker;
        this.autoSyncEnabled = autoSyncEnabled;
    }

    @Scheduled(fixedRateString = "${ratealert.auto-sync.interval:600000}")
    public void autoSync() {
        if (!autoSyncEnabled) {
            return;
        }
        log.info("Запуск автоматической синхронизации курсов...");
        try {
            int count = rateImport.sync();
            log.info("Автоматическая синхронизация завершена, загружено валют: {}", count);
            alertChecker.check();
            log.info("Проверка порогов завершена");
        } catch (Exception e) {
            log.error("Ошибка автоматической синхронизации: {}", e.getMessage());
        }
    }
}