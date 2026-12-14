package com.abelium.inatrace.components.advance.api;

import com.abelium.inatrace.api.ApiBaseEntity;
import com.abelium.inatrace.components.user.api.ApiUser;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentStatus;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentType;
import com.abelium.inatrace.tools.converters.SimpleDateConverter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Auditable correction or reversal of an advance. The amount is signed: a negative
 * value reduces the open advance, a positive value restores it.
 */
@Validated
public class ApiAdvanceAdjustment extends ApiBaseEntity {

    @Schema(description = "Advance being corrected")
    private Long advancePaymentId;

    @Schema(description = "Allocation being corrected, when applicable")
    private Long allocationId;

    @Schema(description = "Signed adjustment amount")
    private BigDecimal amount;

    @Schema(description = "Adjustment type")
    private AdvanceAdjustmentType type;

    @Schema(description = "Short reason for the correction")
    @Size(max = 500)
    private String reason;

    @Schema(description = "Adjustment status")
    private AdvanceAdjustmentStatus status;

    @Schema(description = "User who recorded the adjustment")
    private ApiUser recordedBy;

    @Schema(description = "When the adjustment was recorded")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant recordedAt;

    @Schema(description = "User who approved the adjustment")
    private ApiUser approvedBy;

    @Schema(description = "When the adjustment was approved")
    @JsonSerialize(converter = SimpleDateConverter.Serialize.class)
    @JsonDeserialize(using = SimpleDateConverter.Deserialize.class)
    private Instant approvedAt;

    public Long getAdvancePaymentId() {
        return advancePaymentId;
    }

    public void setAdvancePaymentId(Long advancePaymentId) {
        this.advancePaymentId = advancePaymentId;
    }

    public Long getAllocationId() {
        return allocationId;
    }

    public void setAllocationId(Long allocationId) {
        this.allocationId = allocationId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public AdvanceAdjustmentType getType() {
        return type;
    }

    public void setType(AdvanceAdjustmentType type) {
        this.type = type;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public AdvanceAdjustmentStatus getStatus() {
        return status;
    }

    public void setStatus(AdvanceAdjustmentStatus status) {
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

    public ApiUser getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(ApiUser approvedBy) {
        this.approvedBy = approvedBy;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }
}
