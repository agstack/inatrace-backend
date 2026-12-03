package com.abelium.inatrace.components.currencies;

import com.abelium.inatrace.components.currencies.provider.ExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateService;
import com.abelium.inatrace.components.currencies.provider.frankfurter.FrankfurterExchangeRateProvider;
import com.abelium.inatrace.components.currencies.provider.legacy.LegacyExchangeRateProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks production property resolution without a database or a provider call. */
class CurrencyProviderWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(Providers.class);

    @Test
    void defaultPropertiesAreInjectedIntoProviders() {
        runner.withPropertyValues("INAtrace.exchangerate.apiKey=synthetic-key")
                .run(context -> {
                    FrankfurterExchangeRateProvider frankfurter =
                            context.getBean(FrankfurterExchangeRateProvider.class);
                    LegacyExchangeRateProvider legacy =
                            context.getBean(LegacyExchangeRateProvider.class);
                    ExchangeRateService router =
                            context.getBean(ExchangeRateService.class);

                    assertEquals("https://api.frankfurter.dev/v2",
                            ReflectionTestUtils.getField(frankfurter, "baseURL"));
                    assertEquals(30000L,
                            ReflectionTestUtils.getField(frankfurter, "requestTimeoutMs"));
                    assertEquals("http://api.exchangeratesapi.io/v1",
                            ReflectionTestUtils.getField(legacy, "baseURL"));
                    assertEquals("synthetic-key",
                            ReflectionTestUtils.getField(legacy, "apiKey"));
                    assertEquals(30000L,
                            ReflectionTestUtils.getField(legacy, "requestTimeoutMs"));
                    assertEquals("auto",
                            ReflectionTestUtils.getField(router, "configuredProvider"));
                    assertEquals(Boolean.TRUE,
                            ReflectionTestUtils.getField(router, "fallbackEnabled"));
                    assertEquals("legacy", primaryProviderId(router));
                    assertEquals("frankfurter", fallbackProviderId(router));
                });
    }

    @Test
    void autoUsesFrankfurterWhenTheLegacyKeyIsMissing() {
        runner.run(context -> {
            ExchangeRateService router = context.getBean(ExchangeRateService.class);
            assertEquals("auto", ReflectionTestUtils.getField(router, "configuredProvider"));
            assertEquals("frankfurter", primaryProviderId(router));
            assertEquals("legacy", fallbackProviderId(router));
        });
    }

    @Test
    void legacyAliasesAreUsedWhenExplicitLegacyPropertiesAreAbsent() {
        runner.withPropertyValues(
                        "INAtrace.exchangerate.apiKey=old-key",
                        "INAtrace.exchangerate.baseURL=http://old.example/v1",
                        "INAtrace.exchangerate.requestTimeoutMs=725")
                .run(context -> {
                    LegacyExchangeRateProvider legacy =
                            context.getBean(LegacyExchangeRateProvider.class);
                    assertEquals("old-key", ReflectionTestUtils.getField(legacy, "apiKey"));
                    assertEquals("http://old.example/v1",
                            ReflectionTestUtils.getField(legacy, "baseURL"));
                    assertEquals(725L,
                            ReflectionTestUtils.getField(legacy, "requestTimeoutMs"));
                });
    }

    @Test
    void explicitFrankfurterProviderIsPrimaryEvenWithLegacyKey() {
        runner.withPropertyValues(
                        "INAtrace.exchangerate.provider=frankfurter",
                        "INAtrace.exchangerate.apiKey=synthetic-key")
                .run(context -> {
                    ExchangeRateService router = context.getBean(ExchangeRateService.class);
                    assertEquals("frankfurter", primaryProviderId(router));
                    assertEquals("legacy", fallbackProviderId(router));
                });
    }

    @Test
    void explicitLegacyPropertiesOverrideAliases() {
        runner.withPropertyValues(
                        "INAtrace.exchangerate.apiKey=old-key",
                        "INAtrace.exchangerate.baseURL=http://old.example/v1",
                        "INAtrace.exchangerate.requestTimeoutMs=725",
                        "INAtrace.exchangerate.legacy.apiKey=new-key",
                        "INAtrace.exchangerate.legacy.baseURL=http://new.example/v1",
                        "INAtrace.exchangerate.legacy.requestTimeoutMs=999")
                .run(context -> {
                    LegacyExchangeRateProvider legacy =
                            context.getBean(LegacyExchangeRateProvider.class);
                    assertEquals("new-key", ReflectionTestUtils.getField(legacy, "apiKey"));
                    assertEquals("http://new.example/v1",
                            ReflectionTestUtils.getField(legacy, "baseURL"));
                    assertEquals(999L,
                            ReflectionTestUtils.getField(legacy, "requestTimeoutMs"));
                });
    }

    @Test
    void routerAndFrankfurterUseExplicitProperties() {
        runner.withPropertyValues(
                        "INAtrace.exchangerate.provider=legacy",
                        "INAtrace.exchangerate.fallback.enabled=false",
                        "INAtrace.exchangerate.frankfurter.baseURL=http://127.0.0.1:9876/v2",
                        "INAtrace.exchangerate.frankfurter.requestTimeoutMs=888")
                .run(context -> {
                    FrankfurterExchangeRateProvider frankfurter =
                            context.getBean(FrankfurterExchangeRateProvider.class);
                    ExchangeRateService router = context.getBean(ExchangeRateService.class);
                    assertEquals("http://127.0.0.1:9876/v2",
                            ReflectionTestUtils.getField(frankfurter, "baseURL"));
                    assertEquals(888L,
                            ReflectionTestUtils.getField(frankfurter, "requestTimeoutMs"));
                    assertEquals("legacy",
                            ReflectionTestUtils.getField(router, "configuredProvider"));
                    assertEquals(Boolean.FALSE,
                            ReflectionTestUtils.getField(router, "fallbackEnabled"));
                    assertEquals("legacy", primaryProviderId(router));
                    assertEquals("frankfurter", fallbackProviderId(router));
                });
    }

    @Configuration(proxyBeanMethods = false)
    @Import({
            FrankfurterExchangeRateProvider.class,
            LegacyExchangeRateProvider.class,
            ExchangeRateService.class
    })
    static class Providers {
    }

    private static String primaryProviderId(ExchangeRateService router) {
        ExchangeRateProvider provider = ReflectionTestUtils.invokeMethod(router, "primary");
        return provider == null ? null : provider.id();
    }

    private static String fallbackProviderId(ExchangeRateService router) {
        ExchangeRateProvider provider = ReflectionTestUtils.invokeMethod(router, "fallback");
        return provider == null ? null : provider.id();
    }
}
