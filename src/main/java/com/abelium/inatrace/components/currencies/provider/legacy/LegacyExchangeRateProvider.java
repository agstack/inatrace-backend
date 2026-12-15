package com.abelium.inatrace.components.currencies.provider.legacy;

import com.abelium.inatrace.components.currencies.api.ApiCurrencyRatesResponse;
import com.abelium.inatrace.components.currencies.api.ApiCurrencySymbolsResponse;
import com.abelium.inatrace.components.currencies.provider.CurrencyDefinition;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateProviderException;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateQuote;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Existing exchangeratesapi.io/apilayer provider, kept as an optional fallback.
 */
@Component
public class LegacyExchangeRateProvider implements ExchangeRateProvider {

    private static final String PROVIDER_ID = "legacy";
    private static final String BASE_CURRENCY = "EUR";

    @Value("${INAtrace.exchangerate.legacy.baseURL:${INAtrace.exchangerate.baseURL:http://api.exchangeratesapi.io/v1}}")
    private String baseURL;

    @Value("${INAtrace.exchangerate.legacy.apiKey:${INAtrace.exchangerate.apiKey:}}")
    private String apiKey;

    @Value("${INAtrace.exchangerate.legacy.requestTimeoutMs:${INAtrace.exchangerate.requestTimeoutMs:30000}}")
    private long requestTimeoutMs;

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isAvailable() {
        return StringUtils.isNotBlank(baseURL) && StringUtils.isNotBlank(apiKey);
    }

    @Override
    public List<CurrencyDefinition> fetchCurrencies() {
        try {
            ApiCurrencySymbolsResponse response = webClient().get()
                    .uri(builder -> builder.pathSegment("symbols")
                            .queryParam("access_key", apiKey)
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(ApiCurrencySymbolsResponse.class)
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .block();
            if (response == null || !response.isSuccess() || response.getSymbols() == null) {
                throw new ExchangeRateProviderException(PROVIDER_ID, "currencies",
                        "Legacy provider returned no currency symbols.");
            }
            Map<String, CurrencyDefinition> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : response.getSymbols().entrySet()) {
                String code = normalizeCode(entry.getKey());
                String label = StringUtils.trimToNull(entry.getValue());
                if (code != null && label != null) {
                    result.putIfAbsent(code, new CurrencyDefinition(code, label));
                }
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
        try {
            ApiCurrencyRatesResponse response = webClient().get()
                    .uri(builder -> builder.pathSegment("latest")
                            .queryParam("access_key", apiKey)
                            .queryParam("base", BASE_CURRENCY)
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(ApiCurrencyRatesResponse.class)
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .block();
            return snapshotFromResponse(response, null, requiredCurrencies, "latest");
        } catch (ExchangeRateProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new ExchangeRateProviderException(PROVIDER_ID, "latest", e);
        }
    }

    @Override
    public ExchangeRateSnapshot fetchHistorical(LocalDate requestedDate, Set<String> requiredCurrencies) {
        try {
            String isoDate = DateTimeFormatter.ISO_LOCAL_DATE.format(requestedDate);
            ApiCurrencyRatesResponse response = webClient().get()
                    .uri(builder -> builder.pathSegment(isoDate)
                            .queryParam("access_key", apiKey)
                            .queryParam("base", BASE_CURRENCY)
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(ApiCurrencyRatesResponse.class)
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .block();
            return snapshotFromResponse(response, requestedDate, requiredCurrencies, "historical");
        } catch (ExchangeRateProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new ExchangeRateProviderException(PROVIDER_ID, "historical", e);
        }
    }

    private ExchangeRateSnapshot snapshotFromResponse(ApiCurrencyRatesResponse response,
                                                      LocalDate requestedDate,
                                                      Set<String> requiredCurrencies,
                                                      String operation) {
        if (!validRates(response)) {
            throw new ExchangeRateProviderException(PROVIDER_ID, operation,
                    "Legacy provider returned an invalid rate response.");
        }
        LocalDate effectiveDate = toLocalDate(response.getDate());
        if (requestedDate != null && effectiveDate.isAfter(requestedDate)) {
            return ExchangeRateSnapshot.empty();
        }
        Set<String> required = requiredCurrencies == null
                ? Set.of()
                : new LinkedHashSet<>(requiredCurrencies);
        Map<String, ExchangeRateQuote> quotes = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : response.getRates().entrySet()) {
            String code = normalizeCode(entry.getKey());
            BigDecimal rate = entry.getValue();
            if (code == null || rate == null || rate.signum() <= 0) {
                continue;
            }
            if (!required.isEmpty() && !required.contains(code)) {
                continue;
            }
            quotes.put(code, new ExchangeRateQuote(BASE_CURRENCY, code, effectiveDate, rate));
        }
        return new ExchangeRateSnapshot(quotes);
    }

    private static boolean validRates(ApiCurrencyRatesResponse response) {
        return response != null
                && response.isSuccess()
                && BASE_CURRENCY.equalsIgnoreCase(response.getBase())
                && response.getDate() != null
                && response.getRates() != null
                && !response.getRates().isEmpty();
    }

    private WebClient webClient() {
        return WebClient.create(StringUtils.trimToEmpty(baseURL));
    }

    private static LocalDate toLocalDate(Date date) {
        return date.toInstant().atZone(ZoneId.of("GMT")).toLocalDate();
    }

    private static String normalizeCode(String code) {
        String trimmed = StringUtils.trimToNull(code);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }
}
