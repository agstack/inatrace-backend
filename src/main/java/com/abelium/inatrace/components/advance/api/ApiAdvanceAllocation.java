package com.abelium.inatrace.components.advance.api;

import com.abelium.inatrace.api.ApiBaseEntity;
import com.abelium.inatrace.components.company.api.ApiUserCustomer;
import com.abelium.inatrace.components.facility.api.ApiFacility;
import com.abelium.inatrace.components.user.api.ApiUser;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocationStatus;
import com.abelium.inatrace.tools.converters.SimpleDateConverter;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

import java.math.BigDecimal;
import java.time.Instant;

/** Deduction of an advance from one delivery. */
@Validated
public class ApiAdvanceAllocation extends ApiBaseEntity {

    @Schema(description = "Advance being deducted")
    private Long advancePaymentId;

    @Schema(description = "Season of the advance")
    private String season;

    @Schema(description = "Farmer of the advance")
    private ApiUserCustomer farmer;

    @Schema(description = "Collection point of the advance")
    private ApiFacility collectionPoint;

    @Schema(description = "Delivery that receives the deduction")
    private Long stockOrderId;

    @Schema(description = "Offset payment linked to the deduction, when present")
    private Long paymentId;

    @Schema(description = "Deducted amount")
    private BigDecimal amount;

    @Schema(description = "Currency of the deduction")
    private String currency;

    @Schema(description = "Allocation status")
    private AdvanceAllocationStatus status;

    @Schema(description = "User who recorded the deduction")
    private ApiUser recordedBy;

    @Schema(description = "When the deduction was recorded")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant recordedAt;

    @Schema(description = "User who confirmed the deduction")
    private ApiUser confirmedBy;

    @Schema(description = "When the deduction was confirmed")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant confirmedAt;

    @Schema(description = "Original allocation when this entry is a reversal")
    private Long reversalOfId;

    public Long getAdvancePaymentId() {
        return advancePaymentId;
    }

    public void setAdvancePaymentId(Long advancePaymentId) {
        this.advancePaymentId = advancePaymentId;
    }

    public String getSeason() {
        return season;
    }

    public void setSeason(String season) {
        this.season = season;
    }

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

    public Long getStockOrderId() {
        return stockOrderId;
    }

    public void setStockOrderId(Long stockOrderId) {
        this.stockOrderId = stockOrderId;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public void setPaymentId(Long paymentId) {
        this.paymentId = paymentId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public AdvanceAllocationStatus getStatus() {
        return status;
    }

    public void setStatus(AdvanceAllocationStatus status) {
        this.status = status;
    }

    public ApiUser getRecordedBy() {
        return recordedBy;
    }

    public void setRecordedBy(ApiUser recordedBy) {
        this.recordedBy = recordedBy;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public ApiUser getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(ApiUser confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Long getReversalOfId() {
        return reversalOfId;
    }

    public void setReversalOfId(Long reversalOfId) {
        this.reversalOfId = reversalOfId;
    }
}
