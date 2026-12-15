package com.abelium.inatrace.components.currencies.provider;

import com.abelium.inatrace.components.currencies.provider.frankfurter.FrankfurterExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.legacy.LegacyExchangeRateProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExchangeRateServiceTest {

    private static final LocalDate FRIDAY = LocalDate.of(2026, 11, 27);
    private static final LocalDate SUNDAY = LocalDate.of(2026, 11, 29);

    private FrankfurterExchangeRateProvider frankfurter;
    private LegacyExchangeRateProvider legacy;

    @BeforeEach
    void setUp() {
        frankfurter = mock(FrankfurterExchangeRateProvider.class);
        legacy = mock(LegacyExchangeRateProvider.class);
        when(frankfurter.id()).thenReturn("frankfurter");
        when(legacy.id()).thenReturn("legacy");
    }

    @Test
    void primaryFailureUsesConfiguredFallback() {
        when(frankfurter.fetchLatest(anySet()))
                .thenThrow(new ExchangeRateProviderException("frankfurter", "latest", "down"));
        when(legacy.isAvailable()).thenReturn(true);
        when(legacy.fetchLatest(anySet())).thenReturn(snapshot("USD", "1.2", FRIDAY));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", true);
        ExchangeRateSnapshot result = service.fetchLatest(Set.of("USD"));

        assertRate(result, "USD", "1.2");
        verify(legacy).fetchLatest(anySet());
    }

    @Test
    void partialPrimaryResponseIsFilledFromFallback() {
        when(frankfurter.fetchLatest(anySet())).thenReturn(snapshot("USD", "1.1", FRIDAY));
        when(legacy.isAvailable()).thenReturn(true);
        when(legacy.fetchLatest(anySet())).thenReturn(snapshot(
                Map.of("USD", quote("USD", "9", FRIDAY),
                        "GBP", quote("GBP", "0.8", FRIDAY))));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", true);
        ExchangeRateSnapshot result = service.fetchLatest(Set.of("USD", "GBP"));

        assertRate(result, "USD", "1.1");
        assertRate(result, "GBP", "0.8");
    }

    @Test
    void fallbackReceivesOnlyTheMissingCurrencies() {
        when(frankfurter.fetchHistorical(eq(SUNDAY), anySet()))
                .thenReturn(snapshot("USD", "1.1", FRIDAY));
        when(legacy.isAvailable()).thenReturn(true);
        when(legacy.fetchHistorical(eq(SUNDAY), anySet()))
                .thenReturn(snapshot("GBP", "0.8", FRIDAY));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", true);
        ExchangeRateSnapshot result = service.fetchHistorical(SUNDAY, Set.of("USD", "GBP"));

        assertRate(result, "USD", "1.1");
        assertRate(result, "GBP", "0.8");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Set<String>> captor = ArgumentCaptor.forClass(Set.class);
        verify(legacy).fetchHistorical(eq(SUNDAY), captor.capture());
        assertEquals(Set.of("GBP"), captor.getValue());
    }

    @Test
    void fallbackIsNotCalledWhenDisabled() {
        when(frankfurter.fetchLatest(anySet()))
                .thenThrow(new ExchangeRateProviderException("frankfurter", "latest", "down"));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", false);
        ExchangeRateSnapshot result = service.fetchLatest(Set.of("USD"));

        assertTrue(result.isEmpty());
        verify(legacy, never()).fetchLatest(anySet());
    }

    @Test
    void legacyPrimaryUsesFrankfurterFallback() {
        when(legacy.fetchLatest(anySet()))
                .thenThrow(new ExchangeRateProviderException("legacy", "latest", "down"));
        when(frankfurter.isAvailable()).thenReturn(true);
        when(frankfurter.fetchLatest(anySet())).thenReturn(snapshot("USD", "1.2", FRIDAY));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "legacy", true);
        ExchangeRateSnapshot result = service.fetchLatest(Set.of("USD"));

        assertRate(result, "USD", "1.2");
        verify(frankfurter).fetchLatest(anySet());
    }

    @Test
    void bothProvidersFailingReturnsEmptyWithoutThrowing() {
        when(frankfurter.fetchLatest(anySet()))
                .thenThrow(new ExchangeRateProviderException("frankfurter", "latest", "down"));
        when(legacy.isAvailable()).thenReturn(true);
        when(legacy.fetchLatest(anySet()))
                .thenThrow(new ExchangeRateProviderException("legacy", "latest", "down"));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", true);
        ExchangeRateSnapshot result = service.fetchLatest(Set.of("USD"));

        assertTrue(result.isEmpty());
    }

    @Test
    void currencyDiscoveryFallsBackOnPrimaryFailure() {
        when(frankfurter.fetchCurrencies())
                .thenThrow(new ExchangeRateProviderException("frankfurter", "currencies", "down"));
        when(legacy.isAvailable()).thenReturn(true);
        when(legacy.fetchCurrencies()).thenReturn(List.of(
                new CurrencyDefinition("USD", "US Dollar")));

        ExchangeRateService service = new ExchangeRateService(frankfurter, legacy, "frankfurter", true);
        List<CurrencyDefinition> currencies = service.fetchCurrencies();

        assertEquals(1, currencies.size());
        assertEquals("USD", currencies.get(0).getCode());
        verify(legacy).fetchCurrencies();
    }

    private static ExchangeRateSnapshot snapshot(String code, String rate, LocalDate date) {
        return new ExchangeRateSnapshot(Map.of(code, quote(code, rate, date)));
    }

    private static ExchangeRateSnapshot snapshot(Map<String, ExchangeRateQuote> quotes) {
        return new ExchangeRateSnapshot(quotes);
    }

    private static ExchangeRateQuote quote(String code, String rate, LocalDate date) {
        return new ExchangeRateQuote("EUR", code, date, new BigDecimal(rate));
    }

    private static void assertRate(ExchangeRateSnapshot snapshot, String code, String rate) {
        ExchangeRateQuote quote = snapshot.getQuotes().get(code);
        assertTrue(quote != null, "Missing quote for " + code);
        assertEquals(0, new BigDecimal(rate).compareTo(quote.getRate()));
    }
}
