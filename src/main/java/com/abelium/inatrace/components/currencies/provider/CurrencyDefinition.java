package com.abelium.inatrace.components.currencies.provider;

import org.apache.commons.lang3.StringUtils;

/**
 * One currency discovered from an exchange-rate provider.
 */
public class CurrencyDefinition {

    private final String code;
    private final String label;

    public CurrencyDefinition(String code, String label) {
        this.code = StringUtils.trimToNull(code);
        this.label = StringUtils.trimToNull(label);
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public boolean isValid() {
        return code != null && label != null;
    }
}
