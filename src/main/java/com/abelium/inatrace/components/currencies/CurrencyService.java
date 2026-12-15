package com.abelium.inatrace.components.currencies;

import com.abelium.inatrace.api.ApiStatus;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.configuration.ApiRequestObservability;
import com.abelium.inatrace.components.codebook.currencies.CurrencyTypeService;
import com.abelium.inatrace.components.common.BaseService;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateService;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class CurrencyService extends BaseService {

    private static final Logger logger = LoggerFactory.getLogger(CurrencyService.class);
    private static final String CURRENCY = "currency";

    @Autowired
    private CurrencyTypeService currencyTypeService;

    @Autowired
    private ExchangeRateService exchangeRateService;

    @Autowired
    private CurrencyRateStore currencyRateStore;

    public BigDecimal convertFromEur(String to, BigDecimal value) {
        return value.multiply(em.createNamedQuery("CurrencyPair.latestRate", BigDecimal.class).setParameter(CURRENCY, to).getResultList().get(0));
    }

    public BigDecimal convertToEur(String from, BigDecimal value) {
        return value.divide(em.createNamedQuery("CurrencyPair.latestRate", BigDecimal.class).setParameter(CURRENCY, from).getResultList().get(0), 6, RoundingMode.HALF_UP);
    }

    @Transactional
    public BigDecimal convertFromEurAtDate(String to, BigDecimal value, Date date) throws ApiException {
        BigDecimal rate = rateAtDateOrNull(to, date);
        if (rate == null) {
            throw new ApiException(ApiStatus.UPSTREAM_HTTP_ERROR,
                    "No exchange rate available for " + to + " at " + date + ".");
        }
        return value.multiply(rate);
    }

    @Transactional
    public BigDecimal convertToEurAtDate(String from, BigDecimal value, Date date) throws ApiException {
        BigDecimal rate = rateAtDateOrNull(from, date);
        if (rate == null) {
            throw new ApiException(ApiStatus.UPSTREAM_HTTP_ERROR,
                    "No exchange rate available for " + from + " at " + date + ".");
        }
        return value.divide(rate, 6, RoundingMode.HALF_UP);
    }

    public BigDecimal convert(String from, String to, BigDecimal value) {

        if (from.equals(to)) {
            return value;
        } else if ("EUR".equals(from)) {
            return this.convertFromEur(to, value);
        } else if ("EUR".equals(to)) {
            return this.convertToEur(from, value);
        } else {
            return this.convertFromEur(to, this.convertToEur(from, value));
        }
    }

    @Transactional
    public BigDecimal convertAtDate(String from, String to, BigDecimal value, Date date) throws ApiException {

        if (from.equals(to)) {
            return value;
        } else if ("EUR".equals(from)) {
            return this.convertFromEurAtDate(to, value, date);
        } else if ("EUR".equals(to)) {
            return this.convertToEurAtDate(from, value, date);
        } else {
            return this.convertFromEurAtDate(to, this.convertToEurAtDate(from, value, date), date);
        }
    }

    /**
     * Same conversion as {@link #convertAtDate(String, String, BigDecimal, Date)} but returns null
     * when no exchange rate can be obtained (external provider unavailable). Public payloads use it
     * to degrade instead of failing the request.
     */
    @Transactional
    public BigDecimal convertAtDateOrNull(String from, String to, BigDecimal value, Date date) {

        if (from.equals(to)) {
            return value;
        } else if ("EUR".equals(from)) {
            return this.convertFromEurAtDateOrNull(to, value, date);
        } else if ("EUR".equals(to)) {
            return this.convertToEurAtDateOrNull(from, value, date);
        } else {
            BigDecimal valueInEur = this.convertToEurAtDateOrNull(from, value, date);
            if (valueInEur == null) {
                return null;
            }
            return this.convertFromEurAtDateOrNull(to, valueInEur, date);
        }
    }

    @Transactional
    public BigDecimal convertFromEurAtDateOrNull(String to, BigDecimal value, Date date) {

        BigDecimal rate = rateAtDateOrNull(to, date);
        return rate == null ? null : value.multiply(rate);
    }

    @Transactional
    public BigDecimal convertToEurAtDateOrNull(String from, BigDecimal value, Date date) {

        BigDecimal rate = rateAtDateOrNull(from, date);
        return rate == null ? null : value.divide(rate, 6, RoundingMode.HALF_UP);
    }

    /**
     * Returns the EUR based rate for the date, fetching it from the provider when it is missing.
     * A null result means the rate could not be obtained and callers must degrade.
     */
    private BigDecimal rateAtDateOrNull(String currency, Date date) {

        List<BigDecimal> rates = rateAtOrBeforeDateQuery(currency, date).setMaxResults(1).getResultList();
        if (!rates.isEmpty()) {
            return rates.get(0);
        }

        fetchRates(date);

        List<BigDecimal> fetchedRates = rateAtOrBeforeDateQuery(currency, date).setMaxResults(1).getResultList();
        if (fetchedRates.isEmpty()) {
            logger.warn("No exchange rate available for {} at {} (requestId: {})",
                    currency, date, ApiRequestObservability.requestId());
            return null;
        }
        return fetchedRates.get(0);
    }

    @Transactional
    public void fetchRates(Date date) {
        LocalDate requestedDate = toLocalDate(date);
        List<String> enabled = currencyTypeService.getEnabledCurrencyCodes();
        ExchangeRateSnapshot snapshot = exchangeRateService.fetchHistorical(
                requestedDate, new LinkedHashSet<>(enabled));
        currencyRateStore.persist(snapshot, enabled);
    }

    private TypedQuery<BigDecimal> rateAtOrBeforeDateQuery(String currency, Date date) {
        return em.createNamedQuery("CurrencyPair.rateAtOrBeforeDate", BigDecimal.class)
                .setParameter(CURRENCY, currency)
                .setParameter("date", date);
    }

    private static LocalDate toLocalDate(Date date) {
        return date.toInstant().atZone(ZoneId.of("GMT")).toLocalDate();
    }
}
