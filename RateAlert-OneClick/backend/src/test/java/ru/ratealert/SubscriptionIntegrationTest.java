package ru.ratealert;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SubscriptionIntegrationTest {
    private static final String CREDENTIALS = """
            {"email":"student@example.test","password":"test-password-123"}
            """;
    private static final String OTHER = """
            {"email":"other@example.test","password":"test-password-123"}
            """;

    @Test
    void importsRateTriggersEmailAndKeepsSubscriptionsPrivate() throws Exception {
        var application = new SpringApplication(HttpTestConfiguration.class);
        var smtp = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
        smtp.start();
        try {
            verifyScenario(application, smtp);
        } finally {
            smtp.stop();
        }
    }

    private void verifyScenario(SpringApplication application, GreenMail smtp) throws Exception {
        try (var context = application.run(
                "--spring.mail.host=127.0.0.1",
                "--spring.mail.port=" + smtp.getSmtp().getPort(),
                "--spring.config.name=ratealert-integration",
                "--server.address=127.0.0.1",
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:ratealert-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE",
                "--spring.datasource.username=sa",
                "--spring.flyway.locations=classpath:db/h2");
             var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
             var other = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            String base = "http://127.0.0.1:" + port + "/api";
            var jdbc = context.getBean(JdbcTemplate.class);
            jdbc.update("INSERT INTO currencies (code, name) VALUES (?, ?)", "USD", "US Dollar");
            jdbc.update("INSERT INTO rates (code, rate_date, value) VALUES (?, ?, ?)",
                    "USD", LocalDate.of(2026, 12, 13), 85);
            var json = new ObjectMapper();
            assertStatus(401, call(client, base + "/subscriptions", "GET", null));
            assertStatus(201, call(client, base + "/auth/register", "POST", CREDENTIALS));
            assertStatus(204, call(client, base + "/auth/login", "POST", CREDENTIALS));
            assertStatus(201, call(client, base + "/subscriptions", "POST",
                    """
                    {"code":"USD","threshold":90,"direction":"above"}
                    """));

            var before = json.readTree(call(client, base + "/subscriptions", "GET", null).body());
            assertEquals(1, before.size());
            assertFalse(before.get(0).path("triggered").asBoolean());
            long id = before.get(0).path("id").asLong();

            assertStatus(200, call(client, base + "/sync", "POST", null));
            assertStatus(200, call(client, base + "/sync", "POST", null));
            var recorded = json.readTree(call(client, base + "/notifications", "GET", null).body());
            assertEquals(1, recorded.size());
            assertEquals(id, recorded.get(0).path("subscription_id").asLong());
            assertEquals(92, recorded.get(0).path("rate_value").asInt());
            var history = call(client, base + "/rates/USD/history?from=2026-12-13&to=2026-12-14",
                    "GET", null);
            assertStatus(200, history);
            assertEquals(2, json.readTree(history.body()).size());

            assertTrue(smtp.waitForIncomingEmail(5_000, 1));
            var messages = smtp.getReceivedMessages();
            assertEquals(1, messages.length);
            assertEquals("student@example.test", messages[0].getAllRecipients()[0].toString());
            assertTrue(messages[0].getContent().toString().contains("USD"));

            assertStatus(201, call(other, base + "/auth/register", "POST", OTHER));
            assertStatus(204, call(other, base + "/auth/login", "POST", OTHER));
            assertEquals(0, json.readTree(call(other, base + "/subscriptions", "GET", null).body()).size());
            assertEquals(0, json.readTree(call(other, base + "/notifications", "GET", null).body()).size());
            assertStatus(204, call(other, base + "/subscriptions/" + id, "DELETE", null));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM subscriptions", Integer.class));
            assertStatus(204, call(client, base + "/subscriptions/" + id, "DELETE", null));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM subscriptions", Integer.class));
        }
    }

    private HttpResponse<String> call(HttpClient client, String url, String method, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertStatus(int expected, HttpResponse<String> response) {
        assertEquals(expected, response.statusCode(), response.body());
    }

    @Configuration(proxyBeanMethods = false)
    @Import({RateController.class, AccountController.class, AlertChecker.class, EmailNotifier.class})
    @ImportAutoConfiguration({
            ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class,
            JacksonAutoConfiguration.class,
            MailSenderAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            FlywayAutoConfiguration.class
    })
    static class HttpTestConfiguration {
        @Bean
        RateImport rateImport(JdbcTemplate jdbc, TransactionTemplate transaction,
                AlertChecker alerts) throws Exception {
            HttpClient cbr = mock(HttpClient.class);
            HttpResponse<byte[]> response = mock();
            when(response.statusCode()).thenReturn(200);
            when(response.body()).thenReturn("""
                    <ValCurs Date="14.12.2026">
                      <Valute ID="USD"><CharCode>USD</CharCode><Name>US Dollar</Name>
                      <Nominal>1</Nominal><Value>92,00</Value></Valute>
                    </ValCurs>
                    """.getBytes(StandardCharsets.UTF_8));
            when(cbr.<byte[]>send(any(), any())).thenReturn(response);
            return new RateImport(jdbc, transaction, alerts, true, cbr);
        }

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager manager) {
            return new TransactionTemplate(manager);
        }

        @Bean
        TelegramNotifier telegramNotifier() {
            return mock(TelegramNotifier.class);
        }

    }
}
