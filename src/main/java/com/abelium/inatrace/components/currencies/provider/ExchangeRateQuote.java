package com.abelium.inatrace.components.currencies.provider;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One EUR-based rate returned by a provider.
 *
 * <p>The effective date is the date the provider actually quoted. It may be
 * earlier than the requested date (weekends and holidays), and it may differ
 * between currencies in the same response.
 */
public class ExchangeRateQuote {

    private final String base;
    private final String quote;
    private final LocalDate effectiveDate;
    private final BigDecimal rate;

    public ExchangeRateQuote(String base, String quote, LocalDate effectiveDate, BigDecimal rate) {
        this.base = base;
        this.quote = quote;
        this.effectiveDate = effectiveDate;
        this.rate = rate;
    }

    public String getBase() {
        return base;
    }

    public String getQuote() {
        return quote;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public boolean isValid() {
        return "EUR".equalsIgnoreCase(base)
                && quote != null && !quote.isBlank()
                && effectiveDate != null
                && rate != null && rate.signum() > 0;
    }
}
