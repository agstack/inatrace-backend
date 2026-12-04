# Currency provider and recovery

The primary exchange-rate provider is **Frankfurter v2**
(`https://api.frankfurter.dev/v2`). It needs no API key and serves current and
historical EUR-based reference rates. The legacy
`exchangeratesapi.io`/apilayer provider remains available as an **optional
fallback** and can still be selected as the primary provider during rollout.

`INAtrace.exchangerate.provider=auto` is the default when the property is
absent. It keeps the legacy provider as primary when a legacy API key is
configured, so an existing installation does not change provider on update. New
installations using the template get the explicit `frankfurter` value.

## Configuration

```properties
INAtrace.exchangerate.provider = frankfurter

INAtrace.exchangerate.frankfurter.baseURL = https://api.frankfurter.dev/v2
INAtrace.exchangerate.frankfurter.requestTimeoutMs = 30000

INAtrace.exchangerate.legacy.baseURL = http://api.exchangeratesapi.io/v1
INAtrace.exchangerate.legacy.apiKey =
INAtrace.exchangerate.legacy.requestTimeoutMs = 30000

INAtrace.exchangerate.fallback.enabled = true
```

The old `INAtrace.exchangerate.apiKey`, `.baseURL` and `.requestTimeoutMs`
properties remain supported as aliases for the legacy block. The legacy
provider is only available when its API key is nonblank. `provider=legacy`
keeps the old provider as primary and makes Frankfurter the fallback;
`provider=auto` chooses legacy when the key is configured and Frankfurter
otherwise.

If neither provider is available, the application does not fail at startup: it
logs a warning, keeps the rates already stored and retries on the next refresh.

## Fallback behavior

1. The configured primary provider is called first.
2. A total primary failure (transport, 429, 5xx, timeout, invalid JSON, empty
   response) triggers the fallback.
3. For rates, a partial primary response triggers the fallback only for the
   missing currencies. Currency discovery uses the fallback when the primary
   returns no currencies.
4. A primary quote always wins; the fallback never overwrites it.
5. If both providers fail, no new rates are stored and existing rows remain.
6. Logs identify the provider and operation but never the API key, full
   outbound URL or upstream payload.

## Historical dates

Frankfurter can return a different effective date for each currency in the same
historical response. The provider keeps each row's date and the service stores
the rate under that effective date, never under a different requested date.

Conversions use the latest stored rate **on or before** the requested date. This
covers weekends and holidays. A rate is never invented or substituted for a
later date.

- `convertAtDate` throws a controlled `UPSTREAM_HTTP_ERROR` (HTTP 503) when no
  rate can be obtained.
- `convertAtDateOrNull` returns `null` so public payloads can degrade instead
  of returning 500.

## Persistence

- Only enabled currencies are stored.
- Newly discovered currencies are created disabled.
- Crypto and other non-currency assets from Frankfurter are ignored.
- Existing rates and currency rows are never deleted or overwritten.
- A repeated refresh does not duplicate the same currency/date pair.
- This change does not add a `source` column; the provider used is visible in
  the logs. Per-row source attribution would be a separate migration.

## Tests

Provider tests use a synthetic loopback HTTP server; they do not depend on the
public Frankfurter or legacy APIs. They cover currency filtering, current and
historical parsing, per-quote effective dates, exact-date preference,
at-or-before conversion, partial fallback, disabled fallback, both providers
failing, sanitized errors, timeouts, recovery and persistence.

Focused checks:

```bash
mvn -q -DargLine=-Dapi.version=1.43 -Dtest=CurrencyProviderContractTest,CurrencyProviderWiringTest,CurrencyServiceMissingRateTest,CurrencyUpdateSchedulerTest,FrankfurterExchangeRateProviderTest,ExchangeRateServiceTest,FrankfurterCurrencyPersistenceTest test
mvn -q -DargLine=-Dapi.version=1.43 clean verify
```
