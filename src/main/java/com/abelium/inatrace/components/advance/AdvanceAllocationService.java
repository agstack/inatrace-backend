package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.api.ApiPaginatedList;
import com.abelium.inatrace.api.ApiPaginatedRequest;
import com.abelium.inatrace.api.ApiStatus;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.advance.api.ApiAdvanceAllocation;
import com.abelium.inatrace.components.common.BaseService;
import com.abelium.inatrace.components.company.CompanyQueries;
import com.abelium.inatrace.components.user.UserService;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustment;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentStatus;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentType;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocation;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocationStatus;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.payment.Payment;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.security.service.CustomUserDetails;
import com.abelium.inatrace.security.utils.PermissionsUtil;
import com.abelium.inatrace.tools.PaginationTools;
import com.abelium.inatrace.tools.QueryTools;
import com.abelium.inatrace.types.CompanyUserRole;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.torpedoquery.jakarta.jpa.OnGoingLogicalCondition;
import org.torpedoquery.jakarta.jpa.Torpedo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Delivery deductions against confirmed farmer advances.
 *
 * <p>Recording a deduction reduces the advance balance immediately. Supervisor
 * confirmation is a separate approval/reporting state and is exposed by
 * {@link #confirmAllocation(Long, CustomUserDetails)}.
 */
@Service
public class AdvanceAllocationService extends BaseService {

    private static final List<AdvanceAdjustmentType> ADVANCE_BALANCE_TYPES = List.of(
            AdvanceAdjustmentType.ADVANCE_REVERSAL,
            AdvanceAdjustmentType.CORRECTION);

    private final UserService userService;
    private final CompanyQueries companyQueries;

    @Autowired
    public AdvanceAllocationService(UserService userService, CompanyQueries companyQueries) {
        this.userService = userService;
        this.companyQueries = companyQueries;
    }

    @Transactional
    public ApiPaginatedList<ApiAdvanceAllocation> listAllocations(ApiPaginatedRequest request,
                                                                  AdvanceAllocationQueryRequest query,
                                                                  CustomUserDetails user) throws ApiException {

        if (query == null || query.companyId == null) {
            throw new ApiException(ApiStatus.UNAUTHORIZED, "Company ID is required!");
        }

        Company company = companyQueries.fetchCompany(query.companyId);
        PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

        if (query.season != null) {
            query.season = query.season.trim();
        }

        return PaginationTools.createPaginatedResponse(
                em,
                request,
                () -> advanceAllocationQueryObject(request, query),
                AdvanceAllocationMapper::toApiAdvanceAllocation);
    }

    @Transactional
    public ApiAdvanceAllocation confirmAllocation(Long id, CustomUserDetails user) throws ApiException {

        AdvanceAllocation allocation = fetchEntity(id, AdvanceAllocation.class);
        Company company = allocation.getAdvancePayment().getPayingCompany();
        PermissionsUtil.checkUserIfCompanyEnrolledAndHasRole(company.getUsers().stream().toList(), user,
                CompanyUserRole.MANAGER, CompanyUserRole.COMPANY_ADMIN);

        if (allocation.getStatus() == AdvanceAllocationStatus.REVERSED) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "A reversed deduction cannot be confirmed");
        }
        if (allocation.getStatus() == AdvanceAllocationStatus.CONFIRMED) {
            return AdvanceAllocationMapper.toApiAdvanceAllocation(allocation);
        }

        User currentUser = userService.fetchUserById(user.getUserId());
        allocation.setStatus(AdvanceAllocationStatus.CONFIRMED);
        allocation.setConfirmedAt(Instant.now());
        allocation.setConfirmedBy(currentUser);
        em.flush();

        return AdvanceAllocationMapper.toApiAdvanceAllocation(allocation);
    }

    /**
     * Validates and locks the advances for a new offset payment. The returned plans
     * are persisted with the payment in the same transaction.
     */
    @Transactional
    public List<AllocationPlan> prepareAllocations(StockOrder stockOrder,
                                                   BigDecimal paymentAmount,
                                                   String currency,
                                                   Long advancePaymentId,
                                                   BigDecimal advanceAmount) throws ApiException {

        if (advanceAmount == null || advanceAmount.signum() == 0) {
            if (advancePaymentId != null) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR,
                        "Advance amount is required when an advance payment is provided");
            }
            return List.of();
        }
        if (advanceAmount.signum() < 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Advance amount must be positive");
        }
        if (advanceAmount.stripTrailingZeros().scale() > 2) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Advance amount cannot have more than two decimals");
        }
        if (paymentAmount == null || paymentAmount.compareTo(advanceAmount) != 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The offset payment amount must equal the advance amount");
        }
        if (stockOrder == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Delivery is required for an advance deduction");
        }
        if (stockOrder.getOrderType() != OrderType.PURCHASE_ORDER) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Advance deductions are only available for purchase deliveries");
        }
        if (Boolean.TRUE.equals(stockOrder.getPriceDeterminedLater())) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Advance deductions require a delivery with a determined price");
        }
        if (stockOrder.getCost() == null || stockOrder.getProducerUserCustomer() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Advance deductions require a priced delivery with a farmer");
        }

        String normalizedCurrency = normalizeCurrency(currency);
        if (stockOrder.getCurrency() != null
                && !normalizedCurrency.equalsIgnoreCase(stockOrder.getCurrency())) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The payment currency must match the delivery currency");
        }

        BigDecimal payable = payableAmount(stockOrder);
        if (advanceAmount.compareTo(payable) > 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The deduction cannot exceed the delivery payable amount of " + payable.toPlainString());
        }

        if (advancePaymentId != null) {
            return List.of(prepareExplicitAdvance(stockOrder, advancePaymentId, advanceAmount, normalizedCurrency));
        }

        return prepareOldestAdvances(stockOrder, advanceAmount, normalizedCurrency);
    }

    public void persistAllocations(List<AllocationPlan> plans, Payment payment, StockOrder stockOrder, User currentUser) {

        Instant now = Instant.now();
        for (AllocationPlan plan : plans) {
            AdvanceAllocation allocation = new AdvanceAllocation();
            allocation.setAdvancePayment(plan.advancePayment());
            allocation.setStockOrder(stockOrder);
            allocation.setPayment(payment);
            allocation.setAmount(plan.amount());
            allocation.setCurrency(plan.advancePayment().getCurrency());
            allocation.setStatus(AdvanceAllocationStatus.RECORDED);
            allocation.setRecordedAt(now);
            allocation.setRecordedBy(currentUser);
            em.persist(allocation);
        }
    }

    /**
     * Restores the advance balance when an offset payment is deleted. The allocation
     * is reversed and an auditable allocation-reversal adjustment records the change.
     */
    public void reverseForPayment(Payment payment, User currentUser) {

        List<AdvanceAllocation> allocations = em.createQuery(
                        "SELECT a FROM AdvanceAllocation a WHERE a.payment.id = :paymentId AND a.status <> :reversed",
                        AdvanceAllocation.class)
                .setParameter("paymentId", payment.getId())
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .getResultList();

        Instant now = Instant.now();
        for (AdvanceAllocation allocation : allocations) {
            allocation.setStatus(AdvanceAllocationStatus.REVERSED);

            AdvanceAdjustment adjustment = new AdvanceAdjustment();
            adjustment.setAdvancePayment(allocation.getAdvancePayment());
            adjustment.setAllocation(allocation);
            adjustment.setAmount(allocation.getAmount().negate());
            adjustment.setType(AdvanceAdjustmentType.ALLOCATION_REVERSAL);
            adjustment.setReason("Offset payment deleted");
            adjustment.setStatus(AdvanceAdjustmentStatus.CONFIRMED);
            adjustment.setRecordedAt(now);
            adjustment.setRecordedBy(currentUser);
            adjustment.setApprovedAt(now);
            adjustment.setApprovedBy(currentUser);
            em.persist(adjustment);

            // The payment is physically deleted by the existing payment flow; keep the
            // reversed allocation as history without a dangling foreign key.
            allocation.setPayment(null);
        }
    }

    private AllocationPlan prepareExplicitAdvance(StockOrder stockOrder, Long advancePaymentId,
                                                  BigDecimal advanceAmount, String currency) throws ApiException {

        AdvancePayment advance = em.find(AdvancePayment.class, advancePaymentId, LockModeType.PESSIMISTIC_WRITE);
        if (advance == null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid advance payment ID");
        }
        validateAdvanceForDelivery(advance, stockOrder, currency);

        BigDecimal open = openAmount(advance);
        if (open.signum() <= 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "The advance has no open amount");
        }
        if (advanceAmount.compareTo(open) > 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The deduction cannot exceed the advance open amount of " + open.toPlainString());
        }
        rejectDuplicateAllocation(advance.getId(), stockOrder.getId());
        return new AllocationPlan(advance, advanceAmount);
    }

    private List<AllocationPlan> prepareOldestAdvances(StockOrder stockOrder, BigDecimal advanceAmount,
                                                       String currency) throws ApiException {

        List<AdvancePayment> candidates = em.createQuery(
                        "SELECT a FROM AdvancePayment a "
                                + "WHERE a.payingCompany.id = :companyId AND a.farmer.id = :farmerId "
                                + "AND a.status = :confirmed AND a.currency = :currency "
                                + "AND a.activeSeasonKey IS NOT NULL "
                                + "ORDER BY a.advanceDate ASC, a.id ASC",
                        AdvancePayment.class)
                .setParameter("companyId", stockOrder.getCompany().getId())
                .setParameter("farmerId", stockOrder.getProducerUserCustomer().getId())
                .setParameter("confirmed", AdvancePaymentStatus.CONFIRMED)
                .setParameter("currency", currency)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();

        List<AllocationPlan> plans = new ArrayList<>();
        BigDecimal remaining = advanceAmount;
        for (AdvancePayment advance : candidates) {
            if (remaining.signum() == 0) {
                break;
            }
            BigDecimal open = openAmount(advance);
            if (open.signum() <= 0) {
                continue;
            }
            rejectDuplicateAllocation(advance.getId(), stockOrder.getId());

            BigDecimal allocated = remaining.min(open);
            plans.add(new AllocationPlan(advance, allocated));
            remaining = remaining.subtract(allocated);
        }

        if (remaining.signum() > 0) {
            BigDecimal available = advanceAmount.subtract(remaining);
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Only " + available.toPlainString() + " is available from confirmed advances");
        }
        if (plans.isEmpty()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "No confirmed advance is available for this farmer and currency");
        }
        return plans;
    }

    private void validateAdvanceForDelivery(AdvancePayment advance, StockOrder stockOrder, String currency)
            throws ApiException {

        if (advance.getStatus() != AdvancePaymentStatus.CONFIRMED) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Only a confirmed advance can be deducted");
        }
        if (advance.getPayingCompany() == null
                || !advance.getPayingCompany().getId().equals(stockOrder.getCompany().getId())) {
            throw new ApiException(ApiStatus.UNAUTHORIZED, "The advance belongs to another company");
        }
        if (advance.getFarmer() == null
                || !advance.getFarmer().getId().equals(stockOrder.getProducerUserCustomer().getId())) {
            throw new ApiException(ApiStatus.UNAUTHORIZED, "The advance belongs to another farmer");
        }
        if (advance.getCurrency() == null || !advance.getCurrency().equalsIgnoreCase(currency)) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The advance currency must match the payment currency");
        }
    }

    private void rejectDuplicateAllocation(Long advanceId, Long stockOrderId) throws ApiException {
        List<AdvanceAllocation> duplicates = em.createQuery("SELECT a FROM AdvanceAllocation a "
                        + "WHERE a.advancePayment.id = :advanceId AND a.stockOrder.id = :stockOrderId "
                        + "AND a.status <> :reversed", AdvanceAllocation.class)
                .setParameter("advanceId", advanceId)
                .setParameter("stockOrderId", stockOrderId)
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        if (!duplicates.isEmpty()) {
            throw new ApiException(ApiStatus.CONFLICT,
                    "This delivery already has an active deduction from the advance");
        }
    }

    private BigDecimal payableAmount(StockOrder stockOrder) {
        // A current read of the existing payments, not a repeatable-read snapshot.
        List<Payment> payments = em.createQuery("SELECT p FROM Payment p WHERE p.stockOrder.id = :stockOrderId",
                        Payment.class)
                .setParameter("stockOrderId", stockOrder.getId())
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        BigDecimal sumPaid = payments.stream()
                .map(payment -> payment.getTotalPaid() != null ? payment.getTotalPaid() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return stockOrder.getCost().subtract(sumPaid).max(BigDecimal.ZERO);
    }

    private BigDecimal openAmount(AdvancePayment advance) {
        List<AdvanceAllocation> allocations = em.createQuery("SELECT a FROM AdvanceAllocation a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed", AdvanceAllocation.class)
                .setParameter("id", advance.getId())
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        BigDecimal allocated = allocations.stream()
                .map(AdvanceAllocation::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<AdvanceAdjustment> adjustments = em.createQuery("SELECT a FROM AdvanceAdjustment a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed AND a.type IN :types",
                        AdvanceAdjustment.class)
                .setParameter("id", advance.getId())
                .setParameter("reversed", AdvanceAdjustmentStatus.REVERSED)
                .setParameter("types", ADVANCE_BALANCE_TYPES)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        BigDecimal adjusted = adjustments.stream()
                .map(AdvanceAdjustment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return advance.getAmount().subtract(allocated).add(adjusted);
    }

    private AdvanceAllocation advanceAllocationQueryObject(ApiPaginatedRequest request,
                                                           AdvanceAllocationQueryRequest query) {
        AdvanceAllocation proxy = Torpedo.from(AdvanceAllocation.class);
        OnGoingLogicalCondition condition = Torpedo.condition();
        condition = condition.and(proxy.getAdvancePayment().getPayingCompany().getId()).eq(query.companyId);
        if (query.season != null) {
            condition = condition.and(proxy.getAdvancePayment().getSeason()).eq(query.season);
        }
        if (query.farmerId != null) {
            condition = condition.and(proxy.getAdvancePayment().getFarmer().getId()).eq(query.farmerId);
        }
        if (query.collectionPointId != null) {
            condition = condition.and(proxy.getAdvancePayment().getCollectionPoint().getId()).eq(query.collectionPointId);
        }
        if (query.stockOrderId != null) {
            condition = condition.and(proxy.getStockOrder().getId()).eq(query.stockOrderId);
        }
        if (query.status != null) {
            condition = condition.and(proxy.getStatus()).eq(query.status);
        }
        Torpedo.where(condition);

        switch (request.sortBy) {
            case "amount" -> QueryTools.orderBy(request.sort, proxy.getAmount());
            case "recordedAt" -> QueryTools.orderBy(request.sort, proxy.getRecordedAt());
            default -> QueryTools.orderBy(request.sort, proxy.getId());
        }
        return proxy;
    }

    private String normalizeCurrency(String currency) throws ApiException {
        if (currency == null || currency.trim().isEmpty()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Currency is required");
        }
        return currency.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private <E> E fetchEntity(Long id, Class<E> entityClass) throws ApiException {
        if (id == null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid id");
        }
        E entity = em.find(entityClass, id);
        if (entity == null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid id");
        }
        return entity;
    }

    public record AllocationPlan(AdvancePayment advancePayment, BigDecimal amount) {
    }
}
