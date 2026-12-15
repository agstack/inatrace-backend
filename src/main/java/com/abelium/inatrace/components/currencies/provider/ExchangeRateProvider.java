package com.abelium.inatrace.components.currencies.provider;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Source of currency definitions and EUR-based exchange rates.
 *
 * <p>Implementations must not persist anything. The caller validates and stores
 * the quotes, so a provider failure can never leave partial data behind.
 */
public interface ExchangeRateProvider {

    String id();

    boolean isAvailable();

    List<CurrencyDefinition> fetchCurrencies();

    ExchangeRateSnapshot fetchLatest(Set<String> requiredCurrencies);

    ExchangeRateSnapshot fetchHistorical(LocalDate requestedDate, Set<String> requiredCurrencies);
}
