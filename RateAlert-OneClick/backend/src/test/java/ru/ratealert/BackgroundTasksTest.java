package ru.ratealert;

import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

class BackgroundTasksTest {
    private final RateImport importer = mock(RateImport.class);

    @Test
    void disabledScheduleDoesNotStartImport() {
        new ScheduledTasks(importer, false).autoSync();

        verifyNoInteractions(importer);
    }

    @Test
    void enabledScheduleImportsRates() throws Exception {
        new ScheduledTasks(importer, true).autoSync();

        verify(importer).sync();
    }

    @Test
    void failedScheduledImportDoesNotEscape() throws Exception {
        when(importer.sync()).thenThrow(new IOException("offline"));

        assertDoesNotThrow(() -> new ScheduledTasks(importer, true).autoSync());

        verify(importer).sync();
    }

    @Test
    void startupImportsCurrentQuotesBeforeLoadingFiveYearsOfHistory() throws Exception {
        new HistoryLoader(importer).load();

        var ordered = inOrder(importer);
        ordered.verify(importer).sync();
        ordered.verify(importer).loadHistory(2192);
    }

    @Test
    void failedStartupImportSkipsHistory() throws Exception {
        when(importer.sync()).thenThrow(new IOException("offline"));

        assertDoesNotThrow(() -> new HistoryLoader(importer).load());

        verify(importer, never()).loadHistory(anyInt());
    }
}
