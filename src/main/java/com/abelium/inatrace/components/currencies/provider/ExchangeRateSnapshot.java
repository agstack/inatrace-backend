package com.abelium.inatrace.components.currencies.provider;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A validated set of quotes keyed by currency code. The map is never null.
 */
public class ExchangeRateSnapshot {

    private final Map<String, ExchangeRateQuote> quotes;

    public ExchangeRateSnapshot(Map<String, ExchangeRateQuote> quotes) {
        this.quotes = quotes == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(quotes));
    }

    public static ExchangeRateSnapshot empty() {
        return new ExchangeRateSnapshot(Collections.emptyMap());
    }

    public Map<String, ExchangeRateQuote> getQuotes() {
        return quotes;
    }

    public boolean isEmpty() {
        return quotes.isEmpty();
    }
}
