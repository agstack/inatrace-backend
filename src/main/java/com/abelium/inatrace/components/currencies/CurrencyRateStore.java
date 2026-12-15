package com.abelium.inatrace.components.currencies;

import com.abelium.inatrace.components.common.BaseService;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateQuote;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import com.abelium.inatrace.db.entities.codebook.CurrencyType;
import com.abelium.inatrace.db.entities.currencies.CurrencyPair;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Persists provider quotes into {@link CurrencyPair}.
 *
 * <p>Existing rows are never overwritten or deleted. A provider failure cannot
 * remove data because persistence only receives validated snapshots.
 */
@Service
public class CurrencyRateStore extends BaseService {

    @Transactional
    public void persist(ExchangeRateSnapshot snapshot, Collection<String> enabledCurrencyCodes) {
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        CurrencyType eur = findCurrencyType("EUR");
        if (eur == null) {
            logger.warn("Cannot persist exchange rates without the EUR currency type");
            return;
        }
        Set<String> enabled = enabledCurrencyCodes == null
                ? Set.of()
                : new HashSet<>(enabledCurrencyCodes);

        for (ExchangeRateQuote quote : snapshot.getQuotes().values()) {
            if (quote == null || !quote.isValid() || !enabled.contains(quote.getQuote())) {
                continue;
            }
            CurrencyType to = findCurrencyType(quote.getQuote());
            if (to == null) {
                logger.debug("Skipping exchange rate for unknown currency {}", quote.getQuote());
                continue;
            }
            if (rateExists(quote.getQuote(), quote.getEffectiveDate())) {
                continue;
            }
            CurrencyPair pair = new CurrencyPair();
            pair.setFrom(eur);
            pair.setTo(to);
            pair.setDate(java.sql.Date.valueOf(quote.getEffectiveDate()));
            pair.setValue(quote.getRate());
            em.persist(pair);
        }
    }

    @Transactional(readOnly = true)
    public CurrencyType findCurrencyType(String code) {
        return em.createNamedQuery("CurrencyType.getCurrencyTypeByCode", CurrencyType.class)
                .setParameter("code", code)
                .setMaxResults(1)
                .getResultList()
                .stream()
                .findFirst()
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public boolean rateExists(String currencyCode, LocalDate date) {
        return !em.createNamedQuery("CurrencyPair.rateAtDate", BigDecimal.class)
                .setParameter("currency", currencyCode)
                .setParameter("date", java.sql.Date.valueOf(date))
                .setMaxResults(1)
                .getResultList()
                .isEmpty();
    }
}
