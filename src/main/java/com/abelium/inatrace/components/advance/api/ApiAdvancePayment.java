package com.abelium.inatrace.components.advance.api;

import com.abelium.inatrace.api.ApiBaseEntity;
import com.abelium.inatrace.api.types.Lengths;
import com.abelium.inatrace.components.common.api.ApiDocument;
import com.abelium.inatrace.components.company.api.ApiCompanyBase;
import com.abelium.inatrace.components.company.api.ApiUserCustomer;
import com.abelium.inatrace.components.facility.api.ApiFacility;
import com.abelium.inatrace.components.user.api.ApiUser;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentMethod;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.tools.converters.SimpleDateConverter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Advance paid to a farmer before delivery.
 *
 * <p>The same type is used for creation and for responses. On create, the caller
 * supplies company, farmer, collection point, season, method, amount, currency and
 * date; receipt fields are optional. Once the advance is confirmed or has
 * allocations, only a correction/reversal can change the ledger.
 */
@Validated
public class ApiAdvancePayment extends ApiBaseEntity {

    @Schema(description = "Last updated timestamp")
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant updatedTimestamp;

    @Schema(description = "Company that paid the advance")
    private ApiCompanyBase payingCompany;

    @Schema(description = "Farmer who received the advance")
    private ApiUserCustomer farmer;

    @Schema(description = "Collection point of the advance")
    private ApiFacility collectionPoint;

    @Schema(description = "Season code, for example 2026/2027")
    @Size(max = 32)
    private String season;

    @Schema(description = "How the advance was paid")
    private AdvancePaymentMethod paymentMethod;

    @Schema(description = "Advance amount")
    @DecimalMin(value = "0.01")
    private BigDecimal amount;

    @Schema(description = "Advance currency")
    @Size(max = 8)
    private String currency;

    @Schema(description = "Real date of the advance, which can be earlier than the recording date")
    private LocalDate advanceDate;

    @Schema(description = "User who recorded the advance")
    private ApiUser recordedBy;

    @Schema(description = "When the advance was recorded")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant recordedAt;

    @Schema(description = "Receipt number")
    @Size(max = Lengths.DEFAULT)
    private String receiptNumber;

    @Schema(description = "Signed receipt document")
    private ApiDocument receiptDocument;

    @Schema(description = "When the receipt document was attached")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant receiptUploadedAt;

    @Schema(description = "Advance status")
    private AdvancePaymentStatus status;

    @Schema(description = "User who confirmed the advance")
    private ApiUser confirmedBy;

    @Schema(description = "Company of the user who confirmed the advance")
    private ApiCompanyBase confirmedByCompany;

    @Schema(description = "When the advance was confirmed")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant confirmedAt;

    @Schema(description = "Amount already deducted from deliveries")
    private BigDecimal deductedAmount;

    @Schema(description = "Signed sum of advance corrections")
    private BigDecimal adjustedAmount;

    @Schema(description = "Amount still open on the advance")
    private BigDecimal openAmount;

    @Schema(description = "Adjustment history, populated on detail responses")
    private List<ApiAdvanceAdjustment> adjustments;

    public Instant getUpdatedTimestamp() {
        return updatedTimestamp;
    }

    public void setUpdatedTimestamp(Instant updatedTimestamp) {
        this.updatedTimestamp = updatedTimestamp;
    }

    public ApiCompanyBase getPayingCompany() {
        return payingCompany;
    }

    public void setPayingCompany(ApiCompanyBase payingCompany) {
        this.payingCompany = payingCompany;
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

    public String getSeason() {
        return season;
    }

    public void setSeason(String season) {
        this.season = season;
    }

    public AdvancePaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(AdvancePaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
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

    public LocalDate getAdvanceDate() {
        return advanceDate;
    }

    public void setAdvanceDate(LocalDate advanceDate) {
        this.advanceDate = advanceDate;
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

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }

    public ApiDocument getReceiptDocument() {
        return receiptDocument;
    }

    public void setReceiptDocument(ApiDocument receiptDocument) {
        this.receiptDocument = receiptDocument;
    }

    public Instant getReceiptUploadedAt() {
        return receiptUploadedAt;
    }

    public void setReceiptUploadedAt(Instant receiptUploadedAt) {
        this.receiptUploadedAt = receiptUploadedAt;
    }

    public AdvancePaymentStatus getStatus() {
        return status;
    }

    public void setStatus(AdvancePaymentStatus status) {
        this.status = status;
    }

    public ApiUser getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(ApiUser confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public ApiCompanyBase getConfirmedByCompany() {
        return confirmedByCompany;
    }

    public void setConfirmedByCompany(ApiCompanyBase confirmedByCompany) {
        this.confirmedByCompany = confirmedByCompany;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public BigDecimal getDeductedAmount() {
        return deductedAmount;
    }

    public void setDeductedAmount(BigDecimal deductedAmount) {
        this.deductedAmount = deductedAmount;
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

    public List<ApiAdvanceAdjustment> getAdjustments() {
        return adjustments;
    }

    public void setAdjustments(List<ApiAdvanceAdjustment> adjustments) {
        this.adjustments = adjustments;
    }
}
