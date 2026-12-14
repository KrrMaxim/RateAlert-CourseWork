package ru.ratealert;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Element;

@Service
class RateImport {
    private final HttpClient http;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    private final boolean embedded;

    private final AlertChecker alertChecker;

    @Autowired
    RateImport(JdbcTemplate jdbc, TransactionTemplate transaction, AlertChecker alertChecker,
            @Value("${ratealert.embedded:true}") boolean embedded) {
        this(jdbc, transaction, alertChecker, embedded, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build());
    }

    RateImport(JdbcTemplate jdbc, TransactionTemplate transaction, AlertChecker alertChecker,
            boolean embedded, HttpClient http) {
        this.http = http;
        this.embedded = embedded;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.alertChecker = alertChecker;
    }

    @Value("${ratealert.cbr.daily-url:https://www.cbr.ru/scripts/XML_daily.asp}")
    private String dailyUrl = "https://www.cbr.ru/scripts/XML_daily.asp";

    int sync() throws Exception {
        var request = HttpRequest.newBuilder(URI.create(dailyUrl))
                .timeout(Duration.ofSeconds(15)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("ЦБ вернул HTTP " + response.statusCode());
        }

        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var root = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(response.body())).getDocumentElement();
        var date = LocalDate.parse(root.getAttribute("Date"), DateTimeFormatter.ofPattern("dd.MM.uuuu"));
        var nodes = root.getElementsByTagName("Valute");
        var rates = new ArrayList<Rate>();
        for (int i = 0; i < nodes.getLength(); i++) {
            var node = (Element) nodes.item(i);
            var value = decimal(node, "Value").divide(decimal(node, "Nominal"), MathContext.DECIMAL128);
            rates.add(new Rate(field(node, "CharCode"), field(node, "Name"), value));
        }
        if (rates.isEmpty()) {
            throw new IOException("ЦБ вернул пустой список валют");
        }

        transaction.executeWithoutResult(status -> {
            for (var rate : rates) {
                if (embedded) {
                    jdbc.update("MERGE INTO currencies (code, name) KEY (code) VALUES (?, ?)",
                            rate.code(), rate.name());
                    jdbc.update("MERGE INTO rates (code, rate_date, value) KEY (code, rate_date) VALUES (?, ?, ?)",
                            rate.code(), date, rate.value());
                    continue;
                }
                jdbc.update("""
                        INSERT INTO currencies (code, name) VALUES (?, ?)
                        ON CONFLICT (code) DO UPDATE SET name = EXCLUDED.name
                        """, rate.code(), rate.name());
                jdbc.update("""
                        INSERT INTO rates (code, rate_date, value) VALUES (?, ?, ?)
                        ON CONFLICT (code, rate_date) DO UPDATE SET value = EXCLUDED.value
                        """, rate.code(), date, rate.value());
            }
        });
        alertChecker.check();
        return rates.size();
    }

    void loadHistory(int days) throws Exception {
        var format = DateTimeFormatter.ofPattern("dd/MM/uuuu");
        var parse = DateTimeFormatter.ofPattern("dd.MM.uuuu");
        var to = LocalDate.now();
        var from = to.minusDays(days);
        String sql = embedded
                ? "MERGE INTO rates (code, rate_date, value) KEY (code, rate_date) VALUES (?, ?, ?)"
                : "INSERT INTO rates (code, rate_date, value) VALUES (?, ?, ?) "
                + "ON CONFLICT (code, rate_date) DO UPDATE SET value = EXCLUDED.value";

        var currencies = fetch(dailyUrl).getElementsByTagName("Valute");
        for (int i = 0; i < currencies.getLength(); i++) {
            var currency = (Element) currencies.item(i);
            String code = field(currency, "CharCode");
            Integer saved = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM rates WHERE code = ? AND rate_date >= ?",
                    Integer.class, code, from);
            if (saved != null && saved > days * 0.6) {
                continue;
            }

            var records = fetch("https://www.cbr.ru/scripts/XML_dynamic.asp?date_req1=" + from.format(format)
                    + "&date_req2=" + to.format(format)
                    + "&VAL_NM_RQ=" + currency.getAttribute("ID")).getElementsByTagName("Record");
            var rows = new ArrayList<Object[]>();
            for (int j = 0; j < records.getLength(); j++) {
                var record = (Element) records.item(j);
                var value = decimal(record, "Value").divide(decimal(record, "Nominal"), MathContext.DECIMAL128);
                rows.add(new Object[] {code, LocalDate.parse(record.getAttribute("Date"), parse), value});
            }
            jdbc.batchUpdate(sql, rows);
        }
    }

    private Element fetch(String url) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("ЦБ вернул HTTP " + response.statusCode());
        }
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(response.body())).getDocumentElement();
    }

    private static String field(Element element, String name) {
        return element.getElementsByTagName(name).item(0).getTextContent().strip();
    }

    private static BigDecimal decimal(Element element, String name) {
        return new BigDecimal(field(element, name).replace(',', '.'));
    }

    private record Rate(String code, String name, BigDecimal value) {
    }
}
