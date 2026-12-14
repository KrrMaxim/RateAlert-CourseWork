package ru.ratealert;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AlertCheckerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionTemplate transaction = mock(TransactionTemplate.class);
    private final TelegramNotifier notifier = mock(TelegramNotifier.class);
    private final AlertChecker checker = new AlertChecker(jdbc, transaction, notifier, mock(EmailNotifier.class));

    @BeforeEach
    void executeTransactionCallback() {
        doAnswer(call -> {
            Consumer<TransactionStatus> callback =
                    call.getArgument(0);
            callback.accept(new SimpleTransactionStatus());
            return null;
        }).when(transaction).executeWithoutResult(any());
    }

    @ParameterizedTest
    @CsvSource({"above, 91", "above, 90", "below, 89", "below, 90"})
    void sendsNotificationAndMarksSubscriptionAtOrBeyondThreshold(String direction, String value) {
        stubSubscription(direction, value, false);

        when(jdbc.update("UPDATE subscriptions SET notified = true WHERE id = ? AND notified = false", 7L))
                .thenReturn(1);
        checker.check();

        verify(notifier).send(contains("USD"), eq(42L));
        verify(jdbc).update("UPDATE subscriptions SET notified = true WHERE id = ? AND notified = false", 7L);
    }

    @ParameterizedTest
    @CsvSource({"above, 91, true", "below, 89, true", "above, 89, false", "below, 91, false"})
    void leavesSubscriptionUnchangedWhenNoNewAlertIsDue(String direction, String value, boolean notified) {
        stubSubscription(direction, value, notified);

        checker.check();

        verifyNoInteractions(notifier);
        verify(jdbc).queryForList(anyString());
        verifyNoMoreInteractions(jdbc);
    }

    @ParameterizedTest
    @CsvSource({"above, 89", "below, 91"})
    void rearmsSubscriptionWhenRateReturnsToInactiveSide(String direction, String value) {
        stubSubscription(direction, value, true);

        checker.check();

        verifyNoInteractions(notifier);
        verify(jdbc).update("UPDATE subscriptions SET notified = false WHERE id = ?", 7L);
    }

    private void stubSubscription(String direction, String value, boolean notified) {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of(
                "id", 7L, "code", "USD", "chat_id", 42L,
                "threshold", new BigDecimal("90"), "value", new BigDecimal(value),
                "direction", direction, "notified", notified)));
    }
}
