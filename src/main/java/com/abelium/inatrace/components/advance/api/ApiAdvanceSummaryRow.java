package com.abelium.inatrace.components.advance.api;

import com.abelium.inatrace.components.company.api.ApiUserCustomer;
import com.abelium.inatrace.components.facility.api.ApiFacility;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/** One grouping row of the advance balance report. */
public class ApiAdvanceSummaryRow {

    @Schema(description = "Farmer of the group, when grouping by farmer")
    private ApiUserCustomer farmer;

    @Schema(description = "Collection point of the group, when grouping by collection point")
    private ApiFacility collectionPoint;

    @Schema(description = "Season of the group")
    private String season;

    @Schema(description = "Total advance amount in the group")
    private BigDecimal advanceAmount;

    @Schema(description = "Confirmed advance amount in the group")
    private BigDecimal confirmedAdvanceAmount;

    @Schema(description = "Unconfirmed advance amount in the group")
    private BigDecimal unconfirmedAdvanceAmount;

    @Schema(description = "Total deducted amount in the group")
    private BigDecimal deductedAmount;

    @Schema(description = "Confirmed deducted amount in the group")
    private BigDecimal confirmedDeductedAmount;

    @Schema(description = "Unconfirmed deducted amount in the group")
    private BigDecimal unconfirmedDeductedAmount;

    @Schema(description = "Signed sum of advance corrections in the group")
    private BigDecimal adjustedAmount;

    @Schema(description = "Open amount in the group")
    private BigDecimal openAmount;

    public ApiUserCustomer getFarmer() {
        return farmer;
    }

    public void setFarmer(ApiUserCustomer farmer) {
        this.farmer = farmer;
    }

    public ApiFacility getCollectionPoint() {
        return collectionPoint;
    }

    public void setCollectionPoint(ApiFacility collectionPoint) {
        this.collectionPoint = collectionPoint;
    }

    public String getSeason() {
        return season;
    }

    public void setSeason(String season) {
        this.season = season;
    }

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
}
