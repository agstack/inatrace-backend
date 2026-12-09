package com.abelium.inatrace.components.advance.api;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/** Company advance balance report with totals and grouped rows. */
public class ApiAdvanceSummary {

    @Schema(description = "Total advance amount, excluding reversed advances")
    private BigDecimal advanceAmount;

    @Schema(description = "Confirmed advance amount")
    private BigDecimal confirmedAdvanceAmount;

    @Schema(description = "Unconfirmed advance amount")
    private BigDecimal unconfirmedAdvanceAmount;

    @Schema(description = "Total deducted amount")
    private BigDecimal deductedAmount;

    @Schema(description = "Confirmed deducted amount")
    private BigDecimal confirmedDeductedAmount;

    @Schema(description = "Unconfirmed deducted amount")
    private BigDecimal unconfirmedDeductedAmount;

    @Schema(description = "Signed sum of advance corrections")
    private BigDecimal adjustedAmount;

    @Schema(description = "Total open amount")
    private BigDecimal openAmount;

    @Schema(description = "Grouped report rows")
    private List<ApiAdvanceSummaryRow> rows;

    public BigDecimal getAdvanceAmount() {
        return advanceAmount;
    }

    public void setAdvanceAmount(BigDecimal advanceAmount) {
        this.advanceAmount = advanceAmount;
    }

    public BigDecimal getConfirmedAdvanceAmount() {
        return confirmedAdvanceAmount;
    }

    public void setConfirmedAdvanceAmount(BigDecimal confirmedAdvanceAmount) {
        this.confirmedAdvanceAmount = confirmedAdvanceAmount;
    }

    public BigDecimal getUnconfirmedAdvanceAmount() {
        return unconfirmedAdvanceAmount;
    }

    public void setUnconfirmedAdvanceAmount(BigDecimal unconfirmedAdvanceAmount) {
        this.unconfirmedAdvanceAmount = unconfirmedAdvanceAmount;
    }

    public BigDecimal getDeductedAmount() {
        return deductedAmount;
    }

    public void setDeductedAmount(BigDecimal deductedAmount) {
        this.deductedAmount = deductedAmount;
    }

    public BigDecimal getConfirmedDeductedAmount() {
        return confirmedDeductedAmount;
    }

    public void setConfirmedDeductedAmount(BigDecimal confirmedDeductedAmount) {
        this.confirmedDeductedAmount = confirmedDeductedAmount;
    }

    public BigDecimal getUnconfirmedDeductedAmount() {
        return unconfirmedDeductedAmount;
    }

    public void setUnconfirmedDeductedAmount(BigDecimal unconfirmedDeductedAmount) {
        this.unconfirmedDeductedAmount = unconfirmedDeductedAmount;
    }

    public BigDecimal getAdjustedAmount() {
        return adjustedAmount;
    }

    public void setAdjustedAmount(BigDecimal adjustedAmount) {
        this.adjustedAmount = adjustedAmount;
    }

    public BigDecimal getOpenAmount() {
        return openAmount;
    }

    public void setOpenAmount(BigDecimal openAmount) {
        this.openAmount = openAmount;
    }

    public List<ApiAdvanceSummaryRow> getRows() {
        return rows;
    }

    public void setRows(List<ApiAdvanceSummaryRow> rows) {
        this.rows = rows;
    }
}
