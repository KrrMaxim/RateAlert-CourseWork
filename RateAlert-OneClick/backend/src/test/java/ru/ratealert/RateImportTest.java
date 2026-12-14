package ru.ratealert;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RateImportTest {
    private static final String DAILY = """
            <ValCurs Date="12.12.2026">
              <Valute ID="R1"><CharCode> JPY </CharCode><Name>Yen</Name>
                <Nominal>100</Nominal><Value>62,50</Value></Valute>
            </ValCurs>
            """;
    private final HttpClient http = mock(HttpClient.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionTemplate transaction = mock(TransactionTemplate.class);
    private final AlertChecker checker = mock(AlertChecker.class);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesNormalizedDailyQuoteUsingSelectedDatabaseDialect(boolean embedded) throws Exception {
        var reply = response(200, DAILY);
        when(http.<byte[]>send(any(HttpRequest.class), any())).thenReturn(reply);
        doAnswer(call -> {
            Consumer<TransactionStatus> callback = call.getArgument(0);
            callback.accept(new SimpleTransactionStatus());
            return null;
        }).when(transaction).executeWithoutResult(any());

        assertEquals(1, importer(embedded).sync());

        String write = embedded ? "MERGE INTO" : "INSERT INTO";
        var ordered = inOrder(jdbc, checker);
        ordered.verify(jdbc).update(startsWith(write + " currencies"), eq("JPY"), eq("Yen"));
        ordered.verify(jdbc).update(startsWith(write + " rates"), eq("JPY"),
                eq(LocalDate.of(2026, 12, 12)), eq(new BigDecimal("0.625")));
        ordered.verify(checker).check();
    }

    @Test
    void rejectsHttpErrorBeforeWritingAnyData() throws Exception {
        var reply = response(503, "");
        when(http.<byte[]>send(any(HttpRequest.class), any())).thenReturn(reply);

        assertTrue(assertThrows(IOException.class, importer(false)::sync).getMessage().contains("503"));
        verifyNoInteractions(jdbc, transaction, checker);
    }

    @Test
    void rejectsEmptyDailyFeed() throws Exception {
        var reply = response(200, "<ValCurs Date=\"12.12.2026\"/>");
        when(http.<byte[]>send(any(HttpRequest.class), any())).thenReturn(reply);

        assertThrows(IOException.class, importer(false)::sync);
        verifyNoInteractions(jdbc, transaction, checker);
    }

    @Test
    void skipsHistoryWhenEnoughQuotesAreAlreadySaved() throws Exception {
        var reply = response(200, DAILY);
        when(http.<byte[]>send(any(HttpRequest.class), any())).thenReturn(reply);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("JPY"), any(LocalDate.class)))
                .thenReturn(7);

        importer(true).loadHistory(10);

        verify(http).send(any(HttpRequest.class), any());
        verify(jdbc, never()).batchUpdate(anyString(), anyList());
    }

    @Test
    void importsMissingHistoryAsNormalizedBatch() throws Exception {
        String history = """
                <ValCurs><Record Date="11.12.2026">
                  <Nominal>100</Nominal><Value>60,00</Value>
                </Record></ValCurs>
                """;
        var reply = response(200, DAILY);
        var historyReply = response(200, history);
        when(http.<byte[]>send(any(HttpRequest.class), any())).thenReturn(reply).thenReturn(historyReply);
        ArgumentCaptor<List<Object[]>> batch = ArgumentCaptor.captor();

        importer(false).loadHistory(10);

        verify(jdbc).batchUpdate(startsWith("INSERT INTO rates"), batch.capture());
        assertEquals(1, batch.getValue().size());
        Object[] row = batch.getValue().getFirst();
        assertEquals("JPY", row[0]);
        assertEquals(LocalDate.of(2026, 12, 11), row[1]);
        assertEquals(0, new BigDecimal("0.60").compareTo((BigDecimal) row[2]));
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(2)).send(requests.capture(), any());
        assertTrue(requests.getAllValues().getLast().uri().getQuery().contains("VAL_NM_RQ=R1"));
    }

    private RateImport importer(boolean embedded) {
        return new RateImport(jdbc, transaction, checker, embedded, http);
    }

    private HttpResponse<byte[]> response(int status, String body) {
        HttpResponse<byte[]> response = mock();
        when(response.statusCode()).thenReturn(status);
        if (!body.isEmpty()) {
            when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        }
        return response;
    }
}
