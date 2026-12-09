package com.abelium.inatrace.db.entities.advance;

import com.abelium.inatrace.api.types.Lengths;
import com.abelium.inatrace.db.base.TimestampEntity;
import com.abelium.inatrace.db.entities.common.User;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Auditable correction or reversal. The original advance/allocation is never
 * edited; this entry records what changed, who asked for it and why.
 */
@Entity
@Table(indexes = {
        @Index(name = "idx_advance_adjustment_payment_status", columnList = "advancePayment_id, status"),
        @Index(name = "idx_advance_adjustment_allocation", columnList = "allocation_id")
})
public class AdvanceAdjustment extends TimestampEntity {

    @Version
    private Long entityVersion;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "advancePayment_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_adjustment_payment"))
    private AdvancePayment advancePayment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "allocation_id",
            foreignKey = @ForeignKey(name = "FK_advance_adjustment_allocation"))
    private AdvanceAllocation allocation;

    /**
     * Signed amount: negative entries reduce the advance, positive entries restore
     * it after a reversal.
     */
    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = Lengths.ENUM)
    private AdvanceAdjustmentType type;

    @Column(nullable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = Lengths.ENUM)
    private AdvanceAdjustmentStatus status = AdvanceAdjustmentStatus.RECORDED;

    @Column(nullable = false)
    private Instant recordedAt;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "recordedBy_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_adjustment_recorded_by"))
    private User recordedBy;

    @Column
    private Instant approvedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approvedBy_id",
            foreignKey = @ForeignKey(name = "FK_advance_adjustment_approved_by"))
    private User approvedBy;

    public Long getEntityVersion() {
        return entityVersion;
    }

    public AdvancePayment getAdvancePayment() {
        return advancePayment;
    }

    public void setAdvancePayment(AdvancePayment advancePayment) {
        this.advancePayment = advancePayment;
    }

    public AdvanceAllocation getAllocation() {
        return allocation;
    }

    public void setAllocation(AdvanceAllocation allocation) {
        this.allocation = allocation;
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

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public User getRecordedBy() {
        return recordedBy;
    }

    public void setRecordedBy(User recordedBy) {
        this.recordedBy = recordedBy;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public User getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(User approvedBy) {
        this.approvedBy = approvedBy;
    }
}
