package com.abelium.inatrace.components.currencies.provider;

/**
 * Expected failure while talking to an exchange-rate provider.
 */
public class ExchangeRateProviderException extends RuntimeException {

    private final String providerId;
    private final String operation;

    public ExchangeRateProviderException(String providerId, String operation, String message) {
        super(message);
        this.providerId = providerId;
        this.operation = operation;
    }

    public ExchangeRateProviderException(String providerId, String operation, Throwable cause) {
        super("Provider request failed: "
                + (cause == null ? "unknown error" : cause.getClass().getSimpleName()), cause);
        this.providerId = providerId;
        this.operation = operation;
    }

    public String getProviderId() {
        return providerId;
    }

    public String getOperation() {
        return operation;
    }
}
