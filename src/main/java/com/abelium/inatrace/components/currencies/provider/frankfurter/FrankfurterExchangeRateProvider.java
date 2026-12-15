package com.abelium.inatrace.components.currencies.provider.frankfurter;

import com.abelium.inatrace.components.currencies.provider.CurrencyDefinition;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateProviderException;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateQuote;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Frankfurter v2 provider.
 *
 * <p>Frankfurter returns an array of rows, and each currency can have a
 * different effective date in the same historical response. The provider keeps
 * the effective date of each row; the caller persists it as-is.
 */
@Component
public class FrankfurterExchangeRateProvider implements ExchangeRateProvider {

    private static final String PROVIDER_ID = "frankfurter";
    private static final String BASE_CURRENCY = "EUR";

    @Value("${INAtrace.exchangerate.frankfurter.baseURL:https://api.frankfurter.dev/v2}")
    private String baseURL;

    @Value("${INAtrace.exchangerate.frankfurter.requestTimeoutMs:30000}")
    private long requestTimeoutMs;

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isAvailable() {
        return StringUtils.isNotBlank(baseURL);
    }

    @Override
    public List<CurrencyDefinition> fetchCurrencies() {
        try {
            List<FrankfurterCurrency> currencies = webClient().get()
                    .uri(builder -> builder.pathSegment("currencies").build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(new ParameterizedTypeReference<List<FrankfurterCurrency>>() {
                    })
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .block();
            if (currencies == null) {
                throw new ExchangeRateProviderException(PROVIDER_ID, "currencies",
                        "Frankfurter returned an empty currency response.");
            }
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            Map<String, CurrencyDefinition> result = new LinkedHashMap<>();
            for (FrankfurterCurrency currency : currencies) {
                if (currency == null || !"currency".equalsIgnoreCase(currency.getType())) {
                    continue;
                }
                String code = normalizeCode(currency.getIsoCode());
                if (code == null) {
                    continue;
                }
                if (currency.getStartDate() != null && currency.getStartDate().isAfter(today)) {
                    continue;
                }
                if (currency.getEndDate() != null && currency.getEndDate().isBefore(today)) {
                    continue;
                }
                String label = StringUtils.defaultIfBlank(
                        StringUtils.trimToNull(currency.getName()), code);
                result.putIfAbsent(code, new CurrencyDefinition(code, label));
            }
            return List.copyOf(result.values());
        } catch (ExchangeRateProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new ExchangeRateProviderException(PROVIDER_ID, "currencies", e);
        }
    }

    @Override
    public ExchangeRateSnapshot fetchLatest(Set<String> requiredCurrencies) {
        return snapshotFromRows(fetchRateRows(null), null, requiredCurrencies);
    }

    @Override
    public ExchangeRateSnapshot fetchHistorical(LocalDate requestedDate, Set<String> requiredCurrencies) {
        return snapshotFromRows(fetchRateRows(requestedDate), requestedDate, requiredCurrencies);
    }

    private List<FrankfurterRateRow> fetchRateRows(LocalDate requestedDate) {
        try {
            List<FrankfurterRateRow> rows = webClient().get()
                    .uri(builder -> {
                        builder.pathSegment("rates").queryParam("base", BASE_CURRENCY);
                        if (requestedDate != null) {
                            builder.queryParam("date", requestedDate);
                        }
                        return builder.build();
                    })
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(new ParameterizedTypeReference<List<FrankfurterRateRow>>() {
                    })
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .block();
            if (rows == null) {
                throw new ExchangeRateProviderException(PROVIDER_ID,
                        requestedDate == null ? "latest" : "historical",
                        "Frankfurter returned an empty rate response.");
            }
            return rows;
        } catch (ExchangeRateProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new ExchangeRateProviderException(PROVIDER_ID,
                    requestedDate == null ? "latest" : "historical", e);
        }
    }

    private ExchangeRateSnapshot snapshotFromRows(List<FrankfurterRateRow> rows,
                                                  LocalDate requestedDate,
                                                  Set<String> requiredCurrencies) {
        Set<String> required = requiredCurrencies == null
                ? Set.of()
                : new LinkedHashSet<>(requiredCurrencies);
        Map<String, FrankfurterRateRow> best = new LinkedHashMap<>();
        for (FrankfurterRateRow row : rows) {
            if (row == null || row.getDate() == null
                    || !BASE_CURRENCY.equalsIgnoreCase(row.getBase())) {
                continue;
            }
            String code = normalizeCode(row.getQuote());
            if (code == null || (!required.isEmpty() && !required.contains(code))) {
                continue;
            }
            if (requestedDate != null && row.getDate().isAfter(requestedDate)) {
                continue;
            }
            FrankfurterRateRow current = best.get(code);
            if (shouldReplace(current, row, requestedDate)) {
                best.put(code, row);
            }
        }

        Map<String, ExchangeRateQuote> quotes = new LinkedHashMap<>();
        for (Map.Entry<String, FrankfurterRateRow> entry : best.entrySet()) {
            FrankfurterRateRow row = entry.getValue();
            if (row.getRate() == null || row.getRate().signum() <= 0) {
                continue;
            }
            quotes.put(entry.getKey(), new ExchangeRateQuote(
                    BASE_CURRENCY, entry.getKey(), row.getDate(), row.getRate()));
        }
        return new ExchangeRateSnapshot(quotes);
    }

    private static boolean shouldReplace(FrankfurterRateRow current,
                                         FrankfurterRateRow candidate,
                                         LocalDate requestedDate) {
        if (current == null) {
            return true;
        }
        if (requestedDate != null) {
            boolean candidateExact = candidate.getDate().equals(requestedDate);
            boolean currentExact = current.getDate().equals(requestedDate);
            if (candidateExact != currentExact) {
                return candidateExact;
            }
            if (currentExact) {
                return false;
            }
        }
        return candidate.getDate().isAfter(current.getDate());
    }

    private WebClient webClient() {
        return WebClient.create(StringUtils.trimToEmpty(baseURL));
    }

    private static String normalizeCode(String code) {
        String trimmed = StringUtils.trimToNull(code);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }
}
