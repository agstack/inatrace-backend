package com.abelium.inatrace.components.currencies.provider;

import com.abelium.inatrace.components.currencies.provider.frankfurter.FrankfurterExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.legacy.LegacyExchangeRateProvider;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tries the configured primary provider and optionally fills gaps from a
 * fallback provider.
 *
 * <p>Fallback is used for total failures and for currencies missing from a
 * partial primary response. A quote from the primary provider always wins; the
 * fallback never overwrites it.
 */
@Service
public class ExchangeRateService {

    private static final Logger logger = LoggerFactory.getLogger(ExchangeRateService.class);
    private static final String FRANKFURTER = "frankfurter";
    private static final String LEGACY = "legacy";
    private static final String AUTO = "auto";

    private final FrankfurterExchangeRateProvider frankfurterProvider;
    private final LegacyExchangeRateProvider legacyProvider;
    private final String configuredProvider;
    private final boolean fallbackEnabled;

    public ExchangeRateService(FrankfurterExchangeRateProvider frankfurterProvider,
                               LegacyExchangeRateProvider legacyProvider,
                               @Value("${INAtrace.exchangerate.provider:auto}") String configuredProvider,
                               @Value("${INAtrace.exchangerate.fallback.enabled:true}") boolean fallbackEnabled) {
        this.frankfurterProvider = frankfurterProvider;
        this.legacyProvider = legacyProvider;
        this.configuredProvider = configuredProvider;
        this.fallbackEnabled = fallbackEnabled;
    }

    @PostConstruct
    void logConfiguration() {
        logger.info("Exchange rate provider configuration: primary={}, fallback={}, fallbackEnabled={}",
                primary().id(), fallback().id(), fallbackEnabled);
    }

    public List<CurrencyDefinition> fetchCurrencies() {
        ExchangeRateProvider primary = primary();
        try {
            List<CurrencyDefinition> currencies = primary.fetchCurrencies();
            if (currencies != null && !currencies.isEmpty()) {
                return currencies;
            }
            logger.warn("Exchange rate provider {} returned no currencies", primary.id());
        } catch (ExchangeRateProviderException e) {
            logFailure(primary, "currencies", e);
        }

        ExchangeRateProvider fallback = fallback();
        if (fallbackUsable(fallback)) {
            try {
                List<CurrencyDefinition> currencies = fallback.fetchCurrencies();
                if (currencies != null && !currencies.isEmpty()) {
                    logger.info("Using fallback exchange rate provider {} for currencies", fallback.id());
                    return currencies;
                }
                logger.warn("Fallback exchange rate provider {} returned no currencies", fallback.id());
            } catch (ExchangeRateProviderException e) {
                logFailure(fallback, "currencies", e);
            }
        }
        return List.of();
    }

    public ExchangeRateSnapshot fetchLatest(Set<String> requiredCurrencies) {
        return fetchWithFallback(requiredCurrencies, "latest", ExchangeRateProvider::fetchLatest);
    }

    public ExchangeRateSnapshot fetchHistorical(LocalDate requestedDate, Set<String> requiredCurrencies) {
        return fetchWithFallback(requiredCurrencies, "historical",
                (provider, currencies) -> provider.fetchHistorical(requestedDate, currencies));
    }

    private ExchangeRateSnapshot fetchWithFallback(Set<String> requiredCurrencies,
                                                   String operation,
                                                   ProviderCall call) {
        Set<String> required = requiredCurrencies == null
                ? Set.of()
                : new LinkedHashSet<>(requiredCurrencies);
        Map<String, ExchangeRateQuote> quotes = new LinkedHashMap<>();

        ExchangeRateProvider primary = primary();
        try {
            ExchangeRateSnapshot snapshot = call.fetch(primary, required);
            if (snapshot != null) {
                quotes.putAll(snapshot.getQuotes());
            }
        } catch (ExchangeRateProviderException e) {
            logFailure(primary, operation, e);
        }

        Set<String> missing = new LinkedHashSet<>(required);
        missing.removeAll(quotes.keySet());

        ExchangeRateProvider fallback = fallback();
        if (!missing.isEmpty() && fallbackUsable(fallback)) {
            try {
                ExchangeRateSnapshot snapshot = call.fetch(fallback, missing);
                if (snapshot != null) {
                    int filled = 0;
                    for (String code : missing) {
                        ExchangeRateQuote quote = snapshot.getQuotes().get(code);
                        if (quote != null) {
                            quotes.put(code, quote);
                            filled++;
                        }
                    }
                    if (filled > 0) {
                        logger.info("Exchange rate fallback {} filled {} missing quote(s) for {}",
                                fallback.id(), filled, operation);
                    }
                }
            } catch (ExchangeRateProviderException e) {
                logFailure(fallback, operation, e);
            }
        }

        return new ExchangeRateSnapshot(quotes);
    }

    private ExchangeRateProvider primary() {
        if (LEGACY.equalsIgnoreCase(configuredProvider)) {
            return legacyProvider;
        }
        if (FRANKFURTER.equalsIgnoreCase(configuredProvider)) {
            return frankfurterProvider;
        }
        if (configuredProvider != null
                && !configuredProvider.isBlank()
                && !AUTO.equalsIgnoreCase(configuredProvider)) {
            logger.warn("Unknown exchange rate provider '{}'; using auto", configuredProvider);
        }
        // auto: preserve the legacy provider when it is configured, so an
        // existing installation keeps its current primary after an update.
        return legacyProvider.isAvailable() ? legacyProvider : frankfurterProvider;
    }

    private ExchangeRateProvider fallback() {
        return primary() == legacyProvider ? frankfurterProvider : legacyProvider;
    }

    private boolean fallbackUsable(ExchangeRateProvider fallback) {
        return fallbackEnabled && fallback != null && fallback.isAvailable();
    }

    private void logFailure(ExchangeRateProvider provider, String operation, ExchangeRateProviderException e) {
        logger.warn("Exchange rate provider {} failed during {}: {}",
                provider.id(), operation, e.getMessage());
    }

    @FunctionalInterface
    private interface ProviderCall {
        ExchangeRateSnapshot fetch(ExchangeRateProvider provider, Set<String> currencies);
    }
}
