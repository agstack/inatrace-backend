package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.api.ApiPaginatedList;
import com.abelium.inatrace.api.ApiPaginatedRequest;
import com.abelium.inatrace.api.ApiStatus;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.advance.api.ApiAdvanceAdjustment;
import com.abelium.inatrace.components.advance.api.ApiAdvancePayment;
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
import com.abelium.inatrace.db.entities.common.Document;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.security.service.CustomUserDetails;
import com.abelium.inatrace.security.utils.PermissionsUtil;
import com.abelium.inatrace.tools.PaginationTools;
import com.abelium.inatrace.tools.QueryTools;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.UserCustomerType;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.torpedoquery.jakarta.jpa.OnGoingLogicalCondition;
import org.torpedoquery.jakarta.jpa.Torpedo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Farmer advance ledger.
 *
 * <p>The advance exists before any stock order. This service owns the lifecycle that
 * does not depend on deliveries: recording, editing before approval, receipt upload,
 * supervisor confirmation and auditable corrections. Delivery allocations and the
 * offset integration belong to #232.
 */
@Service
public class AdvancePaymentService extends BaseService {

    private static final Pattern SEASON_PATTERN = Pattern.compile("^(\\d{4})(?:/(\\d{4}))?$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final int REASON_MAX_LENGTH = 500;

    private static final List<AdvanceAdjustmentType> ADVANCE_BALANCE_TYPES = List.of(
            AdvanceAdjustmentType.ADVANCE_REVERSAL,
            AdvanceAdjustmentType.CORRECTION);

    private final UserService userService;
    private final CompanyQueries companyQueries;

    @Autowired
    public AdvancePaymentService(UserService userService, CompanyQueries companyQueries) {
        this.userService = userService;
        this.companyQueries = companyQueries;
    }

    @Transactional
    public ApiAdvancePayment createOrUpdateAdvancePayment(ApiAdvancePayment request, CustomUserDetails user)
            throws ApiException {

        if (request == null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "Advance payment is required");
        }

        AdvancePayment entity;
        if (request.getId() != null) {
            entity = fetchEntity(request.getId(), AdvancePayment.class);
            checkEnrolled(entity.getPayingCompany(), user);
            updateAdvance(entity, request, user);
        } else {
            entity = createAdvance(request, user);
        }

        em.flush();
        return toDetail(entity, user.getUserId());
    }

    @Transactional
    public ApiAdvancePayment getAdvancePayment(Long id, CustomUserDetails user) throws ApiException {
        AdvancePayment entity = fetchEntity(id, AdvancePayment.class);
        checkEnrolled(entity.getPayingCompany(), user);
        return toDetail(entity, user.getUserId());
    }

    @Transactional
    public ApiPaginatedList<ApiAdvancePayment> listAdvancePayments(ApiPaginatedRequest request,
                                                                   AdvancePaymentQueryRequest query,
                                                                   CustomUserDetails user) throws ApiException {

        if (query == null || query.companyId == null) {
            throw new ApiException(ApiStatus.UNAUTHORIZED, "Company ID is required!");
        }

        Company company = companyQueries.fetchCompany(query.companyId);
        PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

        if (query.season != null) {
            query.season = normalizeSeason(query.season);
        }

        ApiPaginatedList<ApiAdvancePayment> result = PaginationTools.createPaginatedResponse(
                em,
                request,
                () -> advancePaymentQueryObject(request, query),
                entity -> AdvancePaymentMapper.toApiAdvancePayment(entity, null, null, null, user.getUserId()));

        applyListBalances(result.items);

        return result;
    }

    @Transactional
    public ApiAdvancePayment confirmAdvancePayment(Long id, CustomUserDetails user) throws ApiException {

        AdvancePayment entity = fetchEntity(id, AdvancePayment.class);
        Company company = entity.getPayingCompany();
        PermissionsUtil.checkUserIfCompanyEnrolledAndHasRole(company.getUsers().stream().toList(), user,
                CompanyUserRole.MANAGER, CompanyUserRole.COMPANY_ADMIN);

        if (entity.getStatus() == AdvancePaymentStatus.REVERSED) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "A reversed advance cannot be confirmed");
        }
        if (entity.getStatus() == AdvancePaymentStatus.CONFIRMED) {
            return toDetail(entity, user.getUserId());
        }
        if (entity.getReceiptDocument() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "A receipt document is required before the advance can be confirmed");
        }

        User currentUser = userService.fetchUserById(user.getUserId());
        entity.setStatus(AdvancePaymentStatus.CONFIRMED);
        entity.setConfirmedAt(Instant.now());
        entity.setConfirmedBy(currentUser);
        entity.setConfirmedByCompany(company);
        em.flush();

        return toDetail(entity, user.getUserId());
    }

    @Transactional
    public ApiAdvanceAdjustment createAdjustment(Long advanceId, ApiAdvanceAdjustment request, CustomUserDetails user)
            throws ApiException {

        AdvancePayment advance = fetchEntity(advanceId, AdvancePayment.class);
        checkEnrolled(advance.getPayingCompany(), user);

        if (advance.getStatus() == AdvancePaymentStatus.REVERSED) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "A reversed advance cannot be corrected");
        }
        if (request == null || request.getType() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Adjustment type is required");
        }
        if (request.getAllocationId() != null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST,
                    "Allocation adjustments are not available before delivery allocation is enabled");
        }

        String reason = normalizeReason(request.getReason());
        BigDecimal amount = normalizeAmount(request.getAmount(), "Adjustment amount");
        if (amount.signum() == 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Adjustment amount cannot be zero");
        }
        if (hasPendingReversal(advance.getId())) {
            throw new ApiException(ApiStatus.CONFLICT, "A reversal is already waiting for approval");
        }

        BigDecimal open = currentOpenAmount(advance);
        if (request.getType() == AdvanceAdjustmentType.ADVANCE_REVERSAL) {
            if (open.signum() <= 0) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR, "The advance has no open amount to reverse");
            }
            if (amount.signum() > 0 || amount.abs().compareTo(open) != 0) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR,
                        "An advance reversal must equal the negative open amount");
            }
        } else if (request.getType() == AdvanceAdjustmentType.CORRECTION) {
            BigDecimal newOpen = open.add(amount);
            if (newOpen.signum() <= 0) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR,
                        "A correction cannot close the advance; use an advance reversal");
            }
            if (newOpen.compareTo(advance.getAmount()) > 0) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR,
                        "A correction cannot increase the advance above its original amount");
            }
        } else {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Unsupported adjustment type");
        }

        User currentUser = userService.fetchUserById(user.getUserId());
        AdvanceAdjustment adjustment = new AdvanceAdjustment();
        adjustment.setAdvancePayment(advance);
        adjustment.setAmount(amount);
        adjustment.setType(request.getType());
        adjustment.setReason(reason);
        adjustment.setStatus(AdvanceAdjustmentStatus.RECORDED);
        adjustment.setRecordedAt(Instant.now());
        adjustment.setRecordedBy(currentUser);
        em.persist(adjustment);
        em.flush();

        return AdvancePaymentMapper.toApiAdvanceAdjustment(adjustment);
    }

    @Transactional
    public ApiAdvanceAdjustment confirmAdjustment(Long adjustmentId, CustomUserDetails user) throws ApiException {

        AdvanceAdjustment adjustment = fetchEntity(adjustmentId, AdvanceAdjustment.class);
        AdvancePayment advance = adjustment.getAdvancePayment();
        Company company = advance.getPayingCompany();
        PermissionsUtil.checkUserIfCompanyEnrolledAndHasRole(company.getUsers().stream().toList(), user,
                CompanyUserRole.MANAGER, CompanyUserRole.COMPANY_ADMIN);

        if (adjustment.getStatus() == AdvanceAdjustmentStatus.REVERSED) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "A reversed adjustment cannot be confirmed");
        }
        if (adjustment.getStatus() == AdvanceAdjustmentStatus.CONFIRMED) {
            return AdvancePaymentMapper.toApiAdvanceAdjustment(adjustment);
        }

        User currentUser = userService.fetchUserById(user.getUserId());
        adjustment.setStatus(AdvanceAdjustmentStatus.CONFIRMED);
        adjustment.setApprovedAt(Instant.now());
        adjustment.setApprovedBy(currentUser);

        if (adjustment.getType() == AdvanceAdjustmentType.ADVANCE_REVERSAL) {
            if (currentOpenAmount(advance).signum() != 0) {
                throw new ApiException(ApiStatus.CONFLICT,
                        "The advance balance changed after the reversal was recorded");
            }
            advance.setStatus(AdvancePaymentStatus.REVERSED);
            advance.setActiveSeasonKey(null);
        }
        em.flush();

        return AdvancePaymentMapper.toApiAdvanceAdjustment(adjustment);
    }

    private AdvancePayment createAdvance(ApiAdvancePayment request, CustomUserDetails user) throws ApiException {

        if (request.getPayingCompany() == null || request.getPayingCompany().getId() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Paying company is required");
        }
        if (request.getFarmer() == null || request.getFarmer().getId() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Farmer is required");
        }
        if (request.getCollectionPoint() == null || request.getCollectionPoint().getId() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Collection point is required");
        }
        if (request.getPaymentMethod() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Payment method is required");
        }
        if (request.getAdvanceDate() == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Advance date is required");
        }

        String season = normalizeSeason(request.getSeason());
        String currency = normalizeCurrency(request.getCurrency());
        BigDecimal amount = normalizeAmount(request.getAmount(), "Advance amount");
        if (amount.signum() <= 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Advance amount must be positive");
        }

        Company company = companyQueries.fetchCompany(request.getPayingCompany().getId());
        checkEnrolled(company, user);

        UserCustomer farmer = fetchEntity(request.getFarmer().getId(), UserCustomer.class);
        if (farmer.getCompany() == null || !company.getId().equals(farmer.getCompany().getId())) {
            throw new ApiException(ApiStatus.UNAUTHORIZED, "Farmer does not belong to the paying company");
        }
        if (farmer.getType() != UserCustomerType.FARMER) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "The selected user customer is not a farmer");
        }

        Facility collectionPoint = fetchEntity(request.getCollectionPoint().getId(), Facility.class);
        if (collectionPoint.getCompany() == null
                || !company.getId().equals(collectionPoint.getCompany().getId())) {
            throw new ApiException(ApiStatus.UNAUTHORIZED,
                    "Collection point does not belong to the paying company");
        }

        String activeSeasonKey = activeSeasonKey(company.getId(), farmer.getId(), season);
        if (activeAdvanceExists(activeSeasonKey)) {
            throw new ApiException(ApiStatus.CONFLICT,
                    "An active advance already exists for this farmer and season");
        }

        User currentUser = userService.fetchUserById(user.getUserId());
        AdvancePayment entity = new AdvancePayment();
        entity.setPayingCompany(company);
        entity.setFarmer(farmer);
        entity.setCollectionPoint(collectionPoint);
        entity.setSeason(season);
        entity.setPaymentMethod(request.getPaymentMethod());
        entity.setAmount(amount);
        entity.setCurrency(currency);
        entity.setAdvanceDate(request.getAdvanceDate());
        entity.setRecordedAt(Instant.now());
        entity.setRecordedBy(currentUser);
        entity.setStatus(AdvancePaymentStatus.RECORDED);
        entity.setActiveSeasonKey(activeSeasonKey);
        applyReceipt(entity, request);

        try {
            em.persist(entity);
            em.flush();
        } catch (PersistenceException e) {
            throw new ApiException(ApiStatus.CONFLICT,
                    "An active advance already exists for this farmer and season");
        }

        return entity;
    }

    private void updateAdvance(AdvancePayment entity, ApiAdvancePayment request, CustomUserDetails user)
            throws ApiException {

        if (entity.getStatus() != AdvancePaymentStatus.RECORDED) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Only a recorded advance can be edited; use a correction or reversal");
        }
        if (activeAllocationCount(entity.getId()) > 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "An advance with delivery allocations cannot be edited; use a correction or reversal");
        }
        if (activeAdjustmentCount(entity.getId()) > 0) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "An advance with recorded corrections cannot be edited; use a correction or reversal");
        }

        if (request.getPayingCompany() != null && request.getPayingCompany().getId() != null
                && !entity.getPayingCompany().getId().equals(request.getPayingCompany().getId())) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "The paying company cannot be changed");
        }
        if (request.getFarmer() != null && request.getFarmer().getId() != null
                && !entity.getFarmer().getId().equals(request.getFarmer().getId())) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The farmer cannot be changed; reverse the advance and create a new one");
        }
        if (request.getSeason() != null && !entity.getSeason().equals(normalizeSeason(request.getSeason()))) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "The season cannot be changed; reverse the advance and create a new one");
        }

        if (request.getCollectionPoint() != null && request.getCollectionPoint().getId() != null) {
            Facility collectionPoint = fetchEntity(request.getCollectionPoint().getId(), Facility.class);
            if (collectionPoint.getCompany() == null
                    || !entity.getPayingCompany().getId().equals(collectionPoint.getCompany().getId())) {
                throw new ApiException(ApiStatus.UNAUTHORIZED,
                        "Collection point does not belong to the paying company");
            }
            entity.setCollectionPoint(collectionPoint);
        }
        if (request.getPaymentMethod() != null) {
            entity.setPaymentMethod(request.getPaymentMethod());
        }
        if (request.getAmount() != null) {
            BigDecimal amount = normalizeAmount(request.getAmount(), "Advance amount");
            if (amount.signum() <= 0) {
                throw new ApiException(ApiStatus.VALIDATION_ERROR, "Advance amount must be positive");
            }
            entity.setAmount(amount);
        }
        if (request.getCurrency() != null) {
            entity.setCurrency(normalizeCurrency(request.getCurrency()));
        }
        if (request.getAdvanceDate() != null) {
            entity.setAdvanceDate(request.getAdvanceDate());
        }
        applyReceipt(entity, request);
    }

    private void applyReceipt(AdvancePayment entity, ApiAdvancePayment request) throws ApiException {

        if (request.getReceiptNumber() != null) {
            String receiptNumber = request.getReceiptNumber().trim();
            entity.setReceiptNumber(receiptNumber.isEmpty() ? null : receiptNumber);
        }
        if (request.getReceiptDocument() == null) {
            return;
        }
        if (request.getReceiptDocument().getId() == null) {
            throw new ApiException(ApiStatus.INVALID_REQUEST, "Receipt document ID is required");
        }

        Document document = fetchEntity(request.getReceiptDocument().getId(), Document.class);
        if (entity.getReceiptDocument() == null
                || !entity.getReceiptDocument().getId().equals(document.getId())) {
            entity.setReceiptDocument(document);
            entity.setReceiptUploadedAt(Instant.now());
        }
    }

    private ApiAdvancePayment toDetail(AdvancePayment entity, Long userId) {
        BigDecimal allocated = allocatedAmount(entity.getId());
        BigDecimal adjusted = adjustedAmount(entity.getId());
        List<AdvanceAdjustment> adjustments = em.createQuery(
                        "SELECT a FROM AdvanceAdjustment a WHERE a.advancePayment.id = :id ORDER BY a.id",
                        AdvanceAdjustment.class)
                .setParameter("id", entity.getId())
                .getResultList();
        return AdvancePaymentMapper.toApiAdvancePayment(entity, allocated, adjusted, adjustments, userId);
    }

    private void applyListBalances(List<ApiAdvancePayment> items) {
        if (items.isEmpty()) {
            return;
        }
        List<Long> ids = items.stream().map(ApiAdvancePayment::getId).toList();
        Map<Long, BigDecimal> allocated = allocatedAmounts(ids);
        Map<Long, BigDecimal> adjusted = adjustedAmounts(ids);
        for (ApiAdvancePayment item : items) {
            BigDecimal deducted = allocated.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal correction = adjusted.getOrDefault(item.getId(), BigDecimal.ZERO);
            item.setDeductedAmount(deducted);
            item.setAdjustedAmount(correction);
            item.setOpenAmount(item.getAmount().subtract(deducted).add(correction));
        }
    }

    private BigDecimal currentOpenAmount(AdvancePayment advance) {
        return advance.getAmount()
                .subtract(allocatedAmount(advance.getId()))
                .add(adjustedAmount(advance.getId()));
    }

    private BigDecimal allocatedAmount(Long advanceId) {
        return sumForAdvance("SELECT COALESCE(SUM(a.amount), 0) FROM AdvanceAllocation a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed",
                advanceId, Map.<String, Object>of("reversed", AdvanceAllocationStatus.REVERSED));
    }

    private BigDecimal adjustedAmount(Long advanceId) {
        return sumForAdvance("SELECT COALESCE(SUM(a.amount), 0) FROM AdvanceAdjustment a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed AND a.type IN :types",
                advanceId, Map.<String, Object>of("reversed", AdvanceAdjustmentStatus.REVERSED, "types", ADVANCE_BALANCE_TYPES));
    }

    private Map<Long, BigDecimal> allocatedAmounts(List<Long> advanceIds) {
        List<Object[]> rows = em.createQuery(
                        "SELECT a.advancePayment.id, SUM(a.amount) FROM AdvanceAllocation a "
                                + "WHERE a.advancePayment.id IN :ids AND a.status <> :reversed "
                                + "GROUP BY a.advancePayment.id",
                        Object[].class)
                .setParameter("ids", advanceIds)
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .getResultList();
        return toSumMap(rows);
    }

    private Map<Long, BigDecimal> adjustedAmounts(List<Long> advanceIds) {
        List<Object[]> rows = em.createQuery(
                        "SELECT a.advancePayment.id, SUM(a.amount) FROM AdvanceAdjustment a "
                                + "WHERE a.advancePayment.id IN :ids AND a.status <> :reversed AND a.type IN :types "
                                + "GROUP BY a.advancePayment.id",
                        Object[].class)
                .setParameter("ids", advanceIds)
                .setParameter("reversed", AdvanceAdjustmentStatus.REVERSED)
                .setParameter("types", ADVANCE_BALANCE_TYPES)
                .getResultList();
        return toSumMap(rows);
    }

    private Map<Long, BigDecimal> toSumMap(List<Object[]> rows) {
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Object[] row : rows) {
            result.put((Long) row[0], (BigDecimal) row[1]);
        }
        return result;
    }

    private BigDecimal sumForAdvance(String query, Long advanceId, Map<String, Object> parameters) {
        var typedQuery = em.createQuery(query, BigDecimal.class).setParameter("id", advanceId);
        parameters.forEach(typedQuery::setParameter);
        return typedQuery.getSingleResult();
    }

    private long activeAllocationCount(Long advanceId) {
        return em.createQuery("SELECT COUNT(a) FROM AdvanceAllocation a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed", Long.class)
                .setParameter("id", advanceId)
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .getSingleResult();
    }

    private long activeAdjustmentCount(Long advanceId) {
        return em.createQuery("SELECT COUNT(a) FROM AdvanceAdjustment a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed", Long.class)
                .setParameter("id", advanceId)
                .setParameter("reversed", AdvanceAdjustmentStatus.REVERSED)
                .getSingleResult();
    }

    private boolean hasPendingReversal(Long advanceId) {
        return em.createQuery("SELECT COUNT(a) FROM AdvanceAdjustment a "
                        + "WHERE a.advancePayment.id = :id AND a.type = :type AND a.status <> :reversed", Long.class)
                .setParameter("id", advanceId)
                .setParameter("type", AdvanceAdjustmentType.ADVANCE_REVERSAL)
                .setParameter("reversed", AdvanceAdjustmentStatus.REVERSED)
                .getSingleResult() > 0;
    }

    private boolean activeAdvanceExists(String activeSeasonKey) {
        return em.createQuery("SELECT COUNT(a) FROM AdvancePayment a WHERE a.activeSeasonKey = :key", Long.class)
                .setParameter("key", activeSeasonKey)
                .getSingleResult() > 0;
    }

    private AdvancePayment advancePaymentQueryObject(ApiPaginatedRequest request, AdvancePaymentQueryRequest query) {

        AdvancePayment proxy = Torpedo.from(AdvancePayment.class);
        OnGoingLogicalCondition condition = Torpedo.condition();
        condition = condition.and(proxy.getPayingCompany().getId()).eq(query.companyId);

        if (query.season != null) {
            condition = condition.and(proxy.getSeason()).eq(query.season);
        }
        if (query.farmerId != null) {
            condition = condition.and(proxy.getFarmer().getId()).eq(query.farmerId);
        }
        if (query.collectionPointId != null) {
            condition = condition.and(proxy.getCollectionPoint().getId()).eq(query.collectionPointId);
        }
        if (query.status != null) {
            condition = condition.and(proxy.getStatus()).eq(query.status);
        }

        Torpedo.where(condition);

        switch (request.sortBy) {
            case "season" -> QueryTools.orderBy(request.sort, proxy.getSeason());
            case "advanceDate" -> QueryTools.orderBy(request.sort, proxy.getAdvanceDate());
            case "amount" -> QueryTools.orderBy(request.sort, proxy.getAmount());
            default -> QueryTools.orderBy(request.sort, proxy.getId());
        }

        return proxy;
    }

    private void checkEnrolled(Company company, CustomUserDetails user) throws ApiException {
        PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);
    }

    private String normalizeSeason(String season) throws ApiException {
        if (season == null || season.trim().isEmpty()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Season is required");
        }
        String value = season.trim();
        Matcher matcher = SEASON_PATTERN.matcher(value);
        if (!matcher.matches()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Season must be a year or two consecutive years, for example 2026 or 2026/2027");
        }
        if (matcher.group(2) != null
                && Integer.parseInt(matcher.group(2)) != Integer.parseInt(matcher.group(1)) + 1) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Season years must be consecutive, for example 2026/2027");
        }
        return value;
    }

    private String normalizeCurrency(String currency) throws ApiException {
        if (currency == null || currency.trim().isEmpty()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Currency is required");
        }
        String value = currency.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(value).matches()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Currency must be a three-letter code, for example NGN");
        }
        return value;
    }

    private BigDecimal normalizeAmount(BigDecimal amount, String label) throws ApiException {
        if (amount == null) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, label + " is required");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, label + " cannot have more than two decimals");
        }
        return amount;
    }

    private String normalizeReason(String reason) throws ApiException {
        if (reason == null || reason.trim().isEmpty()) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR, "Adjustment reason is required");
        }
        String value = reason.trim();
        if (value.length() > REASON_MAX_LENGTH) {
            throw new ApiException(ApiStatus.VALIDATION_ERROR,
                    "Adjustment reason cannot exceed " + REASON_MAX_LENGTH + " characters");
        }
        return value;
    }

    private String activeSeasonKey(Long companyId, Long farmerId, String season) {
        return companyId + ":" + farmerId + ":" + season;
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
}
