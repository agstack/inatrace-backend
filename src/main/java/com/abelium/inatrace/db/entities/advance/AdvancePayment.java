package com.abelium.inatrace.db.entities.advance;

import com.abelium.inatrace.api.types.Lengths;
import com.abelium.inatrace.db.base.TimestampEntity;
import com.abelium.inatrace.db.entities.common.Document;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.facility.Facility;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Money paid to a farmer before the first delivery of a season.
 *
 * <p>The header is immutable once it has allocations; corrections are recorded as
 * {@link AdvanceAdjustment} entries instead of editing the original. Only a
 * {@link AdvancePaymentStatus#CONFIRMED} advance is deductible.
 */
@Entity
@Table(
        indexes = {
                @Index(name = "idx_advance_payment_company_season", columnList = "payingCompany_id, season"),
                @Index(name = "idx_advance_payment_farmer_status", columnList = "farmer_id, status"),
                @Index(name = "idx_advance_payment_collection_point", columnList = "collectionPoint_id")
        },
        uniqueConstraints = @UniqueConstraint(name = "UK_advance_payment_active_season",
                columnNames = {"activeSeasonKey"}))
public class AdvancePayment extends TimestampEntity {

    @Version
    private Long entityVersion;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "payingCompany_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_payment_company"))
    private Company payingCompany;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "farmer_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_payment_farmer"))
    private UserCustomer farmer;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "collectionPoint_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_payment_collection_point"))
    private Facility collectionPoint;

    @Column(nullable = false, length = 32)
    private String season;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = Lengths.ENUM)
    private AdvancePaymentMethod paymentMethod;

    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false)
    private LocalDate advanceDate;

    @Column(nullable = false)
    private Instant recordedAt;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "recordedBy_id", nullable = false,
            foreignKey = @ForeignKey(name = "FK_advance_payment_recorded_by"))
    private User recordedBy;

    @Column(length = Lengths.DEFAULT)
    private String receiptNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "receiptDocument_id",
            foreignKey = @ForeignKey(name = "FK_advance_payment_receipt_document"))
    private Document receiptDocument;

    @Column
    private Instant receiptUploadedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = Lengths.ENUM)
    private AdvancePaymentStatus status = AdvancePaymentStatus.RECORDED;

    /**
     * Value of company/farmer/season while the advance is active. It is null after a
     * reversal so a corrected advance does not block a replacement for the same
     * farmer and season. The unique constraint covers a single column because the
     * database cannot express a partial unique index portably.
     */
    @Column(length = Lengths.DEFAULT)
    private String activeSeasonKey;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmedBy_id",
            foreignKey = @ForeignKey(name = "FK_advance_payment_confirmed_by"))
    private User confirmedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmedByCompany_id",
            foreignKey = @ForeignKey(name = "FK_advance_payment_confirmed_by_company"))
    private Company confirmedByCompany;

    @Column
    private Instant confirmedAt;

    public Long getEntityVersion() {
        return entityVersion;
    }

    public Company getPayingCompany() {
        return payingCompany;
    }

    public void setPayingCompany(Company payingCompany) {
        this.payingCompany = payingCompany;
    }

    public UserCustomer getFarmer() {
        return farmer;
    }

    public void setFarmer(UserCustomer farmer) {
        this.farmer = farmer;
    }

    public Facility getCollectionPoint() {
        return collectionPoint;
    }

    public void setCollectionPoint(Facility collectionPoint) {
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

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }

    public Document getReceiptDocument() {
        return receiptDocument;
    }

    public void setReceiptDocument(Document receiptDocument) {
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

    public String getActiveSeasonKey() {
        return activeSeasonKey;
    }

    public void setActiveSeasonKey(String activeSeasonKey) {
        this.activeSeasonKey = activeSeasonKey;
    }

    public User getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(User confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public Company getConfirmedByCompany() {
        return confirmedByCompany;
    }

    public void setConfirmedByCompany(Company confirmedByCompany) {
        this.confirmedByCompany = confirmedByCompany;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }
}
