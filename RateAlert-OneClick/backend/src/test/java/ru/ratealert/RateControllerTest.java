package ru.ratealert;

import java.io.IOException;
import org.springframework.mock.web.MockHttpSession;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RateControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RateImport importer = mock(RateImport.class);
    private final RateController controller = new RateController(jdbc, importer);
    private final MockHttpSession session = new MockHttpSession();

    @org.junit.jupiter.api.BeforeEach
    void login() {
        session.setAttribute("account", new AccountController.Account(42L, "test@example.test"));
    }

    @Test
    void returnsLatestRatesFromDatabase() {
        var rows = List.of(Map.<String, Object>of("code", "USD", "value", new BigDecimal("90")));
        when(jdbc.queryForList(anyString())).thenReturn(rows);

        assertEquals(rows, controller.rates());
    }

    @Test
    void returnsSubscriptionListWithTriggerState() {
        var rows = List.of(Map.<String, Object>of("id", 7L, "triggered", true));
        when(jdbc.queryForList(anyString(), eq(42L))).thenReturn(rows);

        assertEquals(rows, controller.subscriptions(session));
    }

    @Test
    void looksUpCurrencyByUppercaseCode() {
        var quote = Map.<String, Object>of("code", "USD", "value", new BigDecimal("91.25"));
        when(jdbc.queryForList(anyString(), eq("USD"))).thenReturn(List.of(quote));

        assertEquals(quote, controller.rate("usd"));
        verify(jdbc).queryForList(anyString(), eq("USD"));
    }

    @Test
    void reportsMissingQuoteAsNotFound() {
        when(jdbc.queryForList(anyString(), eq("ZZZ"))).thenReturn(List.of());

        var error = assertThrows(ResponseStatusException.class, () -> controller.rate("zzz"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @ParameterizedTest
    @CsvSource({"0, above", "-1, below", "90, sideways"})
    void rejectsInvalidSubscriptionBeforeQueryingDatabase(String threshold, String direction) {
        var input = new RateController.Subscription("usd", new BigDecimal(threshold), direction);

        var error = assertThrows(ResponseStatusException.class, () -> controller.add(input, session));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void createsSubscriptionForCurrentAccount() {
        var threshold = new BigDecimal("90");
        when(jdbc.update(anyString(), eq(threshold), eq("above"), eq("test@example.test"), eq(42L), eq("USD")))
                .thenReturn(1);

        var result = controller.add(new RateController.Subscription("usd", threshold, "above"), session);

        assertEquals(Map.of("created", true), result);
        verify(jdbc).update(anyString(), eq(threshold), eq("above"), eq("test@example.test"), eq(42L), eq("USD"));
    }

    @Test
    void reportsUnknownCurrencyAsBadRequest() {
        var input = new RateController.Subscription("zzz", new BigDecimal("90"), "above");

        var error = assertThrows(ResponseStatusException.class, () -> controller.add(input, session));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void deletesSubscriptionById() {
        controller.delete(7L, session);

        verify(jdbc).update("DELETE FROM subscriptions WHERE id = ? AND user_id = ?", 7L, 42L);
    }

    @Test
    void returnsImportedRateCount() throws Exception {
        when(importer.sync()).thenReturn(50);

        assertEquals(Map.of("imported", 50), controller.sync());
    }

    @Test
    void mapsImportFailureToBadGateway() throws Exception {
        when(importer.sync()).thenThrow(new IOException("test failure"));

        var error = assertThrows(ResponseStatusException.class, controller::sync);

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
    }

    @Test
    void restoresInterruptFlagWhenImportIsInterrupted() throws Exception {
        when(importer.sync()).thenThrow(new InterruptedException());
        try {
            var error = assertThrows(ResponseStatusException.class, controller::sync);

            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
