package com.abelium.inatrace.components.currencies.provider.frankfurter;

import com.abelium.inatrace.components.currencies.provider.CurrencyDefinition;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateProviderException;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateQuote;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrankfurterExchangeRateProviderTest {

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private FrankfurterExchangeRateProvider provider;
    private String currenciesJson = "[]";
    private String ratesJson = "[]";
    private int responseStatus = 200;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/", this::handle);
        server.start();
        provider = new FrankfurterExchangeRateProvider();
        ReflectionTestUtils.setField(provider, "baseURL",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v2");
        ReflectionTestUtils.setField(provider, "requestTimeoutMs", 2000L);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void fetchCurrenciesFiltersCryptoInactiveAndFutureCurrencies() {
        currenciesJson = """
                [
                  {"iso_code":"USD","name":"US Dollar","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"EUR","name":"Euro","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"BTC","name":"Bitcoin","type":"crypto","start_date":"2010-01-01","end_date":null},
                  {"iso_code":"OLD","name":"Old currency","type":"currency","start_date":"1999-01-01","end_date":"2020-01-01"},
                  {"iso_code":"FUT","name":"Future currency","type":"currency","start_date":"2099-01-01","end_date":null},
                  {"iso_code":"XXX","name":"","type":"currency","start_date":"1999-01-01","end_date":null}
                ]
                """;

        List<CurrencyDefinition> currencies = provider.fetchCurrencies();
        Set<String> codes = currencies.stream()
                .map(CurrencyDefinition::getCode)
                .collect(Collectors.toSet());

        assertEquals(Set.of("USD", "EUR", "XXX"), codes);
        assertEquals("XXX", currencies.stream()
                .filter(currency -> "XXX".equals(currency.getCode()))
                .findFirst()
                .orElseThrow()
                .getLabel());
    }

    @Test
    void fetchLatestChoosesTheLatestDateForEachQuote() {
        ratesJson = """
                [
                  {"date":"2026-12-02","base":"EUR","quote":"USD","rate":1.1},
                  {"date":"2026-12-03","base":"EUR","quote":"USD","rate":1.2},
                  {"date":"2026-12-02","base":"EUR","quote":"GBP","rate":0.8},
                  {"date":"2026-12-03","base":"EUR","quote":"GBP","rate":0.9},
                  {"date":"2026-12-03","base":"EUR","quote":"JPY","rate":150}
                ]
                """;

        ExchangeRateSnapshot snapshot = provider.fetchLatest(Set.of("USD", "GBP"));

        assertEquals(Set.of("USD", "GBP"), snapshot.getQuotes().keySet());
        assertQuote(snapshot, "USD", "2026-12-03", "1.2");
        assertQuote(snapshot, "GBP", "2026-12-03", "0.9");
        assertTrue(requests.get(0).contains("base=EUR"));
    }

    @Test
    void fetchHistoricalPreservesEachQuotesEffectiveDate() {
        ratesJson = """
                [
                  {"date":"2026-11-28","base":"EUR","quote":"USD","rate":1.1},
                  {"date":"2026-11-27","base":"EUR","quote":"USD","rate":1.0},
                  {"date":"2026-11-27","base":"EUR","quote":"GBP","rate":0.8},
                  {"date":"2026-11-29","base":"EUR","quote":"AED","rate":3.9},
                  {"date":"2026-11-30","base":"EUR","quote":"JPY","rate":150}
                ]
                """;

        ExchangeRateSnapshot snapshot = provider.fetchHistorical(
                LocalDate.of(2026, 11, 29), Set.of("USD", "GBP", "AED", "JPY"));

        assertEquals(Set.of("USD", "GBP", "AED"), snapshot.getQuotes().keySet());
        assertQuote(snapshot, "USD", "2026-11-28", "1.1");
        assertQuote(snapshot, "GBP", "2026-11-27", "0.8");
        assertQuote(snapshot, "AED", "2026-11-29", "3.9");
        assertTrue(requests.get(0).contains("date=2026-11-29"));
        assertTrue(requests.get(0).contains("base=EUR"));
    }

    @Test
    void fetchHistoricalPrefersTheExactRequestedDate() {
        ratesJson = """
                [
                  {"date":"2026-11-28","base":"EUR","quote":"USD","rate":1.1},
                  {"date":"2026-11-29","base":"EUR","quote":"USD","rate":1.2}
                ]
                """;

        ExchangeRateSnapshot snapshot = provider.fetchHistorical(
                LocalDate.of(2026, 11, 29), Set.of("USD"));

        assertQuote(snapshot, "USD", "2026-11-29", "1.2");
    }

    @Test
    void invalidRatesAndWrongBaseAreIgnored() {
        ratesJson = """
                [
                  {"date":"2026-12-03","base":"EUR","quote":"USD","rate":0},
                  {"date":"2026-12-03","base":"EUR","quote":"GBP","rate":-1},
                  {"date":"2026-12-03","base":"USD","quote":"JPY","rate":150}
                ]
                """;

        assertTrue(provider.fetchLatest(Set.of("USD", "GBP", "JPY")).isEmpty());
    }

    @Test
    void providerHttpFailureIsWrapped() {
        responseStatus = 500;
        ratesJson = "{\"status\":500,\"message\":\"provider down\"}";

        ExchangeRateProviderException error = assertThrows(ExchangeRateProviderException.class,
                () -> provider.fetchLatest(Set.of("USD")));

        assertEquals("frankfurter", error.getProviderId());
        assertEquals("latest", error.getOperation());
    }

    @Test
    void emptyCurrencyResponseIsWrapped() {
        responseStatus = 200;
        currenciesJson = "null";

        assertThrows(ExchangeRateProviderException.class, () -> provider.fetchCurrencies());
    }

    private void assertQuote(ExchangeRateSnapshot snapshot, String code,
                             String expectedDate, String expectedRate) {
        ExchangeRateQuote quote = snapshot.getQuotes().get(code);
        assertTrue(quote != null, "Missing quote for " + code);
        assertEquals(LocalDate.parse(expectedDate), quote.getEffectiveDate());
        assertEquals(0, new BigDecimal(expectedRate).compareTo(quote.getRate()));
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(exchange.getRequestURI().toString());
        String path = exchange.getRequestURI().getPath();
        String body = path.endsWith("/currencies") ? currenciesJson : ratesJson;
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
