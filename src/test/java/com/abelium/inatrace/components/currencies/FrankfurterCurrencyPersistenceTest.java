package com.abelium.inatrace.components.currencies;

import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.codebook.currencies.CurrencyTypeService;
import com.abelium.inatrace.components.currencies.provider.frankfurter.FrankfurterExchangeRateProvider;
import com.abelium.inatrace.db.entities.codebook.CurrencyType;
import com.abelium.inatrace.db.entities.currencies.CurrencyPair;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "INAtrace.exchangerate.provider=frankfurter",
        "INAtrace.exchangerate.fallback.enabled=false"
})
@ActiveProfiles("test")
@Transactional
class FrankfurterCurrencyPersistenceTest extends AbstractMySqlIntegrationTest {

    private static final LocalDate REQUESTED_DATE = LocalDate.of(2026, 11, 29);
    private static final LocalDate LATEST_DATE = LocalDate.of(2026, 12, 3);

    @Autowired private CurrencyService currencyService;
    @Autowired private CurrencyTypeService currencyTypeService;
    @Autowired private FrankfurterExchangeRateProvider frankfurterProvider;
    @Autowired private EntityManager em;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private Object originalBaseURL;
    private Object originalTimeout;

    private String currencyA;
    private String currencyB;
    private String currencyC;
    private String disabled;
    private String discovered;

    private String currenciesJson;
    private String latestJson;
    private String historicalJson;
    private int responseStatus = 200;

    @BeforeEach
    void setUp() throws IOException {
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        currencyA = "A" + suffix;
        currencyB = "B" + suffix;
        currencyC = "C" + suffix;
        disabled = "D" + suffix;
        discovered = "N" + suffix;

        createCurrencyIfMissing("EUR", true);
        createCurrencyIfMissing(currencyA, true);
        createCurrencyIfMissing(currencyB, true);
        createCurrencyIfMissing(currencyC, true);
        createCurrencyIfMissing(disabled, false);
        em.flush();

        currenciesJson = """
                [
                  {"iso_code":"%s","name":"Currency A","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"%s","name":"Currency B","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"%s","name":"Currency C","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"%s","name":"Disabled","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"%s","name":"New currency","type":"currency","start_date":"1999-01-01","end_date":null},
                  {"iso_code":"BTC","name":"Bitcoin","type":"crypto","start_date":"2010-01-01","end_date":null}
                ]
                """.formatted(currencyA, currencyB, currencyC, disabled, discovered);

        latestJson = """
                [
                  {"date":"%s","base":"EUR","quote":"%s","rate":1.1},
                  {"date":"%s","base":"EUR","quote":"%s","rate":2.2},
                  {"date":"%s","base":"EUR","quote":"%s","rate":3.3},
                  {"date":"%s","base":"EUR","quote":"%s","rate":4.4},
                  {"date":"%s","base":"EUR","quote":"%s","rate":5.5}
                ]
                """.formatted(LATEST_DATE, currencyA, LATEST_DATE, currencyB, LATEST_DATE, currencyC,
                LATEST_DATE, disabled, LATEST_DATE, discovered);

        historicalJson = """
                [
                  {"date":"2026-11-28","base":"EUR","quote":"%s","rate":1.2},
                  {"date":"2026-11-27","base":"EUR","quote":"%s","rate":2.3}
                ]
                """.formatted(currencyA, currencyB);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/", this::handle);
        server.start();

        originalBaseURL = ReflectionTestUtils.getField(frankfurterProvider, "baseURL");
        originalTimeout = ReflectionTestUtils.getField(frankfurterProvider, "requestTimeoutMs");
        ReflectionTestUtils.setField(frankfurterProvider, "baseURL",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v2");
        ReflectionTestUtils.setField(frankfurterProvider, "requestTimeoutMs", 2000L);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (originalBaseURL != null) {
            ReflectionTestUtils.setField(frankfurterProvider, "baseURL", originalBaseURL);
        }
        if (originalTimeout != null) {
            ReflectionTestUtils.setField(frankfurterProvider, "requestTimeoutMs", originalTimeout);
        }
    }

    @Test
    void latestRefreshPersistsOnlyEnabledCurrenciesAndCreatesNewOnesDisabled() {
        currencyTypeService.updateCurrencies();

        assertEquals(0, new BigDecimal("1.1").compareTo(rate(currencyA, LATEST_DATE)));
        assertEquals(0, new BigDecimal("2.2").compareTo(rate(currencyB, LATEST_DATE)));
        assertEquals(0, new BigDecimal("3.3").compareTo(rate(currencyC, LATEST_DATE)));
        assertNull(rate(disabled, LATEST_DATE));
        assertNull(rate(discovered, LATEST_DATE));

        CurrencyType created = em.createQuery(
                        "select c from CurrencyType c where c.code = :code", CurrencyType.class)
                .setParameter("code", discovered)
                .getSingleResult();
        assertFalse(created.getEnabled());

        Long crypto = em.createQuery(
                        "select count(c) from CurrencyType c where c.code = 'BTC'", Long.class)
                .getSingleResult();
        assertEquals(0L, crypto);
    }

    @Test
    void historicalConversionStoresEffectiveDatesAndConvertsOnWeekend() throws Exception {
        BigDecimal resultA = currencyService.convertAtDate(
                "EUR", currencyA, new BigDecimal("2"), date(REQUESTED_DATE));
        BigDecimal resultB = currencyService.convertAtDate(
                "EUR", currencyB, BigDecimal.ONE, date(REQUESTED_DATE));

        assertEquals(0, new BigDecimal("2.4").compareTo(resultA));
        assertEquals(0, new BigDecimal("2.3").compareTo(resultB));
        assertEquals(0, new BigDecimal("1.2").compareTo(rate(currencyA, LocalDate.of(2026, 11, 28))));
        assertEquals(0, new BigDecimal("2.3").compareTo(rate(currencyB, LocalDate.of(2026, 11, 27))));
        assertNull(rate(currencyA, REQUESTED_DATE));

        int requestCount = requests.size();
        currencyService.convertAtDate("EUR", currencyA, new BigDecimal("3"), date(REQUESTED_DATE));
        assertEquals(requestCount, requests.size());
        assertEquals(1L, rateCount(currencyA, LocalDate.of(2026, 11, 28)));
    }

    @Test
    void publicConversionDegradesWhenNoHistoricalRateExists() {
        historicalJson = "[]";
        assertNull(currencyService.convertAtDateOrNull(
                "EUR", currencyC, BigDecimal.ONE, date(REQUESTED_DATE)));
        assertThrows(ApiException.class, () -> currencyService.convertAtDate(
                "EUR", currencyC, BigDecimal.ONE, date(REQUESTED_DATE)));
    }

    @Test
    void existingRateIsNotOverwrittenByRefresh() {
        CurrencyType eur = em.createQuery(
                        "select c from CurrencyType c where c.code = 'EUR'", CurrencyType.class)
                .getSingleResult();
        CurrencyType a = em.createQuery(
                        "select c from CurrencyType c where c.code = :code", CurrencyType.class)
                .setParameter("code", currencyA)
                .getSingleResult();
        CurrencyPair existing = new CurrencyPair();
        existing.setFrom(eur);
        existing.setTo(a);
        existing.setDate(java.sql.Date.valueOf(LATEST_DATE));
        existing.setValue(new BigDecimal("9.9"));
        em.persist(existing);
        em.flush();

        currencyTypeService.updateCurrencies();

        assertEquals(0, new BigDecimal("9.9").compareTo(rate(currencyA, LATEST_DATE)));
    }

    @Test
    void providerFailurePersistsNothingAndKeepsExistingRates() {
        responseStatus = 500;
        currencyTypeService.updateCurrencies();
        assertEquals(0L, rateCount(currencyA, LATEST_DATE));
        assertTrue(requests.stream().anyMatch(request -> request.contains("/v2/currencies")));
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(exchange.getRequestURI().toString());
        String path = exchange.getRequestURI().getPath();
        String body = path.endsWith("/currencies")
                ? currenciesJson
                : path.contains("/rates")
                ? (exchange.getRequestURI().getQuery() != null
                    && exchange.getRequestURI().getQuery().contains("date=")
                    ? historicalJson : latestJson)
                : "[]";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(responseStatus, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private void createCurrencyIfMissing(String code, boolean enabled) {
        List<CurrencyType> existing = em.createQuery(
                        "select c from CurrencyType c where c.code = :code", CurrencyType.class)
                .setParameter("code", code)
                .getResultList();
        if (!existing.isEmpty()) {
            return;
        }
        CurrencyType currency = new CurrencyType();
        currency.setCode(code);
        currency.setLabel("Synthetic " + code);
        currency.setEnabled(enabled);
        em.persist(currency);
    }

    private BigDecimal rate(String code, LocalDate date) {
        List<BigDecimal> rates = em.createNamedQuery("CurrencyPair.rateAtDate", BigDecimal.class)
                .setParameter("currency", code)
                .setParameter("date", java.sql.Date.valueOf(date))
                .getResultList();
        return rates.isEmpty() ? null : rates.get(0);
    }

    private long rateCount(String code, LocalDate date) {
        return em.createQuery(
                        "select count(p) from CurrencyPair p where p.to.code = :code and p.date = :date",
                        Long.class)
                .setParameter("code", code)
                .setParameter("date", java.sql.Date.valueOf(date))
                .getSingleResult();
    }

    private static Date date(LocalDate date) {
        return Date.from(date.atStartOfDay(ZoneOffset.UTC).toInstant());
    }
}
