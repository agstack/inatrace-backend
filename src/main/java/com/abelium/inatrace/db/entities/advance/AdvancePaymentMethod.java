package com.abelium.inatrace.db.entities.advance;

/**
 * How the cash advance was handed to the farmer. Offset is intentionally not a
 * valid method here: an advance is money paid before delivery, while offsetting is
 * a deduction recorded later in {@link AdvanceAllocation}.
 */
public enum AdvancePaymentMethod {
    CASH,
    CASH_VIA_COLLECTOR,
    BANK_TRANSFER,
    CHEQUE
}
