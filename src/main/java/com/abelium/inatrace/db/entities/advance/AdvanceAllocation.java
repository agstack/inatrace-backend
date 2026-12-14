package com.abelium.inatrace.db.entities.advance;

import com.abelium.inatrace.api.types.Lengths;
import com.abelium.inatrace.db.base.TimestampEntity;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.payment.Payment;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Amount of a farmer advance deducted from one delivery. Recording the allocation
 * already reduces both balances; confirmation is an approval/reporting state.
 */
@Entity
@Table(indexes = {
        @Index(name = "idx_advance_allocation_lookup", columnList = "advancePayment_id, stockOrder_id, payment_id"),
        @Index(name = "idx_advance_allocation_stock_order", columnList = "stockOrder_id"),
        @Index(name = "idx_advance_allocation_status", columnList = "advancePayment_id, status")
})
public class AdvanceAllocation extends TimestampEntity {

    @Version
    private Long entityVersion;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "advancePayment_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_allocation_payment"))
    private AdvancePayment advancePayment;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "stockOrder_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_allocation_stock_order"))
    private StockOrder stockOrder;

    /**
     * Offset payment created by the existing payment flow. It is optional so a
     * delivery can be deducted before its payment is recorded.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id",
            foreignKey = @ForeignKey(name = "FK_advance_allocation_payment_record"))
    private Payment payment;

    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = Lengths.ENUM)
    private AdvanceAllocationStatus status = AdvanceAllocationStatus.RECORDED;

    @Column(nullable = false)
    private Instant recordedAt;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "recordedBy_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_allocation_recorded_by"))
    private User recordedBy;

    @Column
    private Instant confirmedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmedBy_id",
            foreignKey = @ForeignKey(name = "FK_advance_allocation_confirmed_by"))
    private User confirmedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reversalOf_id",
            foreignKey = @ForeignKey(name = "FK_advance_allocation_reversal_of"))
    private AdvanceAllocation reversalOf;

    public Long getEntityVersion() {
        return entityVersion;
    }

    public AdvancePayment getAdvancePayment() {
        return advancePayment;
    }

    public void setAdvancePayment(AdvancePayment advancePayment) {
        this.advancePayment = advancePayment;
    }

    public StockOrder getStockOrder() {
        return stockOrder;
    }

    public void setStockOrder(StockOrder stockOrder) {
        this.stockOrder = stockOrder;
    }

    public Payment getPayment() {
        return payment;
    }

    public void setPayment(Payment payment) {
        this.payment = payment;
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

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public User getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(User confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public AdvanceAllocation getReversalOf() {
        return reversalOf;
    }

    public void setReversalOf(AdvanceAllocation reversalOf) {
        this.reversalOf = reversalOf;
    }
}
