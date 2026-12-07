package com.abelium.inatrace.components.dashboard;

import com.abelium.inatrace.api.ApiStatus;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.components.dashboard.api.ApiAggregationTimeUnit;
import com.abelium.inatrace.components.dashboard.api.ApiDeliveriesQueryRequest;
import com.abelium.inatrace.components.dashboard.api.ApiDeliveriesTotal;
import com.abelium.inatrace.components.dashboard.api.ApiDeliveriesTotalItem;
import com.abelium.inatrace.components.dashboard.api.ApiProcessingPerformanceRequest;
import com.abelium.inatrace.components.dashboard.api.ApiProcessingPerformanceTotal;
import com.abelium.inatrace.components.dashboard.api.ApiProcessingPerformanceTotalItem;
import com.abelium.inatrace.db.entities.codebook.MeasureUnitType;
import com.abelium.inatrace.db.entities.codebook.SemiProduct;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.processingaction.ProcessingAction;
import com.abelium.inatrace.db.entities.processingaction.ProcessingActionOutputSemiProduct;
import com.abelium.inatrace.db.entities.processingorder.ProcessingOrder;
import com.abelium.inatrace.db.entities.product.FinalProduct;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.Transaction;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.security.service.CustomUserDetails;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.ProcessingActionType;
import com.abelium.inatrace.types.UserCustomerType;
import com.abelium.inatrace.types.UserRole;
import com.abelium.inatrace.types.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dashboard aggregation behaviour, exercised through {@link DashboardService} and the deliveries
 * endpoint.
 *
 * <p>Each delivery aggregation is seeded with a single measurement unit. The service converts
 * stored quantities by the semi-product unit weight only when a {@code semiProductId} filter is
 * present; without it, quantities in different units are summed as stored. The tests therefore do
 * not assert a mixed-unit annual total as a business rule: the kg company is aggregated on its own,
 * and the bag company is queried with its semi-product so the weight conversion is the behaviour
 * under test.
 *
 * <p>The HTTP status for a foreign company is also covered by {@code MultiTenantIsolationTest}
 * (the authorization regression test referenced by the dashboard rows in
 * {@code docs/api-auth-coverage/39-files-reporting.md}); the endpoint cases here additionally pin
 * the JSON response shape.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DashboardAggregationTest extends AbstractMySqlIntegrationTest {

    @Autowired private DashboardService dashboardService;
    @Autowired private EntityManager em;
    @Autowired private MockMvc mockMvc;
    @Autowired private TokenService tokenService;

    @Value("${INATrace.auth.accessTokenCookieName}")
    private String accessCookieName;

    private Long companyAId;
    private Long bagCompanyId;
    private Long emptyCompanyId;
    private Long bagSemiProductId;
    private Long companyBId;
    private Long processingActionId;
    private Long processingOrderId;
    private Long finalProcessingActionId;
    private Long facilityOneId;
    private Long facilityTwoId;
    private Long farmerId;
    private CustomUserDetails owner;
    private CustomUserDetails outsider;
    private CustomUserDetails unaffiliated;
    private User ownerEntity;
    private Cookie ownerSession;
    private Cookie outsiderSession;

    @BeforeEach
    void seed() {
        Company companyA = company("Dashboard company A");
        Company bagCompany = company("Dashboard bag company");
        Company companyB = company("Dashboard company B");
        Company emptyCompany = company("Dashboard empty company");

        User ownerUser = user("dashboard-owner@acme.test");
        ownerEntity = ownerUser;
        User outsiderUser = user("dashboard-outsider@other.test");
        User unaffiliatedUser = user("dashboard-unaffiliated@none.test");
        enroll(ownerUser, companyA);
        enroll(ownerUser, bagCompany);
        enroll(ownerUser, emptyCompany);
        enroll(outsiderUser, companyB);

        MeasureUnitType kg = measure("DASHBOARD_KG", "Dashboard kilogram", BigDecimal.ONE);
        MeasureUnitType bag = measure("DASHBOARD_BAG", "Dashboard bag", new BigDecimal("2.00"));
        MeasureUnitType box = measure("DASHBOARD_BOX", "Dashboard box", new BigDecimal("4.00"));
        SemiProduct semiProduct = semiProduct("Dashboard semi product", kg);
        SemiProduct bagSemiProduct = semiProduct("Dashboard bag product", bag);
        FinalProduct finalProduct = finalProduct("Dashboard final product", box);
        bagSemiProductId = bagSemiProduct.getId();

        Facility facilityOne = facility(companyA, "Dashboard facility one");
        Facility facilityTwo = facility(companyA, "Dashboard facility two");
        UserCustomer farmer = farmer(companyA, "Dashboard farmer");

        // Company A: 10 + 5 in January, 20 in February, all in kg.
        // The first delivery carries every optional flag so the filters can be checked
        // without mixing them into the unit-normalisation scenario.
        purchaseOrder(companyA, semiProduct, kg, LocalDate.of(2026, 1, 10), "10.00",
                facilityOne, farmer, true, true, true);
        purchaseOrder(companyA, semiProduct, kg, LocalDate.of(2026, 1, 20), "5.00",
                facilityTwo, null, null, null, null);
        purchaseOrder(companyA, semiProduct, kg, LocalDate.of(2026, 2, 5), "20.00",
                facilityOne, null, null, null, null);

        // Separate company for the different unit weight: 10 bags * 2 = 20 kg
        // only when the semi-product filter is applied.
        purchaseOrder(bagCompany, bagSemiProduct, bag, LocalDate.of(2026, 1, 15), "10.00",
                null, null, null, null, null);

        // Company B must never appear in company A totals.
        purchaseOrder(companyB, semiProduct, kg, LocalDate.of(2026, 1, 10), "99.00",
                null, null, null, null, null);

        ProcessingAction action = action(companyA, semiProduct, bagSemiProduct);
        ProcessingOrder processingOrder = processingOrder(action, LocalDate.of(2026, 1, 10));
        processingInput(companyA, processingOrder, "100.00");
        processingOutput(companyA, processingOrder, bagSemiProduct, "50.00");

        // Final processing: 100 kg in, 25 boxes out, with a 1 kg / 4 kg unit ratio.
        ProcessingAction finalAction = finalAction(companyA, semiProduct, finalProduct);
        ProcessingOrder finalOrder = processingOrder(finalAction, LocalDate.of(2026, 1, 20));
        processingInput(companyA, finalOrder, "100.00");
        processingFinalOutput(companyA, finalOrder, finalProduct, "25.00");

        ProcessingAction foreignAction = action(companyB, semiProduct, bagSemiProduct);
        ProcessingOrder foreignOrder = processingOrder(foreignAction, LocalDate.of(2026, 1, 10));
        processingInput(companyB, foreignOrder, "900.00");
        processingOutput(companyB, foreignOrder, bagSemiProduct, "900.00");

        companyAId = companyA.getId();
        bagCompanyId = bagCompany.getId();
        companyBId = companyB.getId();
        emptyCompanyId = emptyCompany.getId();
        processingActionId = action.getId();
        processingOrderId = processingOrder.getId();
        finalProcessingActionId = finalAction.getId();
        facilityOneId = facilityOne.getId();
        facilityTwoId = facilityTwo.getId();
        farmerId = farmer.getId();
        owner = new CustomUserDetails(ownerUser);
        outsider = new CustomUserDetails(outsiderUser);
        unaffiliated = new CustomUserDetails(unaffiliatedUser);
        ownerSession = new Cookie(accessCookieName, tokenService.createAccessToken(ownerEntity));
        outsiderSession = new Cookie(accessCookieName, tokenService.createAccessToken(outsiderUser));

        em.flush();
        em.clear();
    }

    @Test
    void emptyCompanyReturnsNoDeliveryTotals() throws Exception {
        ApiDeliveriesTotal total = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(emptyCompanyId, null, null, null),
                owner);

        assertEquals(ApiAggregationTimeUnit.YEAR, total.getUnitType());
        assertTrue(total.getTotals().isEmpty());
    }

    @Test
    void aggregatesPurchaseDeliveriesByDayAndYearForOneCompany() throws Exception {
        ApiDeliveriesTotal byDay = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(companyAId, null, null, null),
                owner);

        Map<String, BigDecimal> daily = totalsByUnit(byDay);
        assertEquals(List.of("2026-01-10", "2026-01-20", "2026-02-05"), daily.keySet().stream().sorted().toList());
        assertDecimal("10.00", daily.get("2026-01-10"));
        assertDecimal("5.00", daily.get("2026-01-20"));
        assertDecimal("20.00", daily.get("2026-02-05"));

        ApiDeliveriesTotal byYear = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(companyAId, null, null, null),
                owner);
        assertDecimal("35.00", totalsByUnit(byYear).get("2026"));
    }

    @Test
    void filtersDeliveriesByProductionDateRange() throws Exception {
        ApiDeliveriesTotal total = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(companyAId, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)),
                owner);

        Map<String, BigDecimal> daily = totalsByUnit(total);
        assertEquals(2, daily.size());
        assertDecimal("10.00", daily.get("2026-01-10"));
        assertDecimal("5.00", daily.get("2026-01-20"));
    }

    @Test
    void filtersDeliveriesByFacility() throws Exception {
        ApiDeliveriesTotal total = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(companyAId, List.of(facilityOneId), null, null, null, null, null, null, null),
                owner);

        Map<String, BigDecimal> daily = totalsByUnit(total);
        assertEquals(List.of("2026-01-10", "2026-02-05"), daily.keySet().stream().sorted().toList());
        assertDecimal("10.00", daily.get("2026-01-10"));
        assertDecimal("20.00", daily.get("2026-02-05"));

        ApiDeliveriesTotal secondFacility = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(companyAId, List.of(facilityTwoId), null, null, null, null, null, null, null),
                owner);
        assertDecimal("5.00", totalsByUnit(secondFacility).get("2026-01-20"));
    }

    @Test
    void filtersDeliveriesByFarmer() throws Exception {
        ApiDeliveriesTotal total = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(companyAId, null, farmerId, null, null, null, null, null, null),
                owner);

        Map<String, BigDecimal> daily = totalsByUnit(total);
        assertEquals(1, daily.size());
        assertDecimal("10.00", daily.get("2026-01-10"));
    }

    @Test
    void filtersDeliveriesByOptionalFlagsAndExcludesUnsetFlags() throws Exception {
        assertDecimal("10.00", onlyTotal(dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(companyAId, null, null, null, null, null, true, null, null),
                owner)));
        assertDecimal("10.00", onlyTotal(dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(companyAId, null, null, null, null, null, null, true, null),
                owner)));
        assertDecimal("10.00", onlyTotal(dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(companyAId, null, null, null, null, null, null, null, true),
                owner)));

        // A false filter matches false rows only; NULL flags stay out of a boolean comparison.
        ApiDeliveriesTotal notWomenShare = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.YEAR,
                deliveryRequest(companyAId, null, null, null, null, null, false, null, null),
                owner);
        assertTrue(notWomenShare.getTotals().isEmpty());
    }

    @Test
    void normalisesDeliveryTotalsBySemiProductUnitWeight() throws Exception {
        ApiDeliveriesTotal total = dashboardService.getDeliveriesAggregatedData(
                ApiAggregationTimeUnit.DAY,
                deliveryRequest(bagCompanyId, bagSemiProductId, null, null),
                owner);

        assertDecimal("20.00", totalsByUnit(total).get("2026-01-15"));
    }

    @Test
    void rejectsUnauthorizedCompanyAccess() {
        ApiException exception = assertThrows(ApiException.class, () ->
                dashboardService.getDeliveriesAggregatedData(
                        ApiAggregationTimeUnit.YEAR,
                        deliveryRequest(companyAId, null, null, null),
                        outsider));

        assertEquals(ApiStatus.UNAUTHORIZED, exception.getApiStatus());
    }

    @Test
    void rejectsUserWithoutAnyCompanyEnrollment() {
        ApiException exception = assertThrows(ApiException.class, () ->
                dashboardService.getDeliveriesAggregatedData(
                        ApiAggregationTimeUnit.YEAR,
                        deliveryRequest(companyAId, null, null, null),
                        unaffiliated));

        assertEquals(ApiStatus.UNAUTHORIZED, exception.getApiStatus());
    }

    @Test
    void rejectsMissingCompanyId() {
        ApiException exception = assertThrows(ApiException.class, () ->
                dashboardService.getDeliveriesAggregatedData(
                        ApiAggregationTimeUnit.YEAR,
                        deliveryRequest(null, null, null, null),
                        owner));

        assertEquals(ApiStatus.VALIDATION_ERROR, exception.getApiStatus());
    }

    @Test
    void calculatesProcessingPerformanceAndRatio() throws Exception {
        ApiProcessingPerformanceTotal total = dashboardService.calculateProcessingPerformanceData(
                processingRequest(companyAId, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)),
                owner);

        assertEquals(ApiAggregationTimeUnit.YEAR, total.getUnitType());
        assertEquals(1, total.getTotals().size());
        ApiProcessingPerformanceTotalItem item = total.getTotals().get(0);
        assertEquals("2026", item.getUnit());
        assertDecimal("50.00", item.getInputQuantity());
        assertDecimal("50.00", item.getOutputQuantity());
        assertDecimal("100", item.getRatio());
        assertEquals("DASHBOARD_BAG", total.getMeasureUnitType().getCode());
    }

    @Test
    void excludesForeignCompanyFromProcessingPerformance() throws Exception {
        // Both records point at company A's processing order, so the action filter still
        // matches them; only the company predicate can keep them out of the totals.
        ProcessingOrder processingOrder = em.find(ProcessingOrder.class, processingOrderId);
        processingInput(em.find(Company.class, companyBId), processingOrder, "900.00");
        processingOutput(em.find(Company.class, companyBId), processingOrder,
                em.find(SemiProduct.class, bagSemiProductId), "900.00");
        em.flush();

        ApiProcessingPerformanceTotal total = dashboardService.calculateProcessingPerformanceData(
                processingRequest(companyAId, null, null),
                owner);

        ApiProcessingPerformanceTotalItem item = total.getTotals().get(0);
        assertDecimal("50.00", item.getInputQuantity());
        assertDecimal("50.00", item.getOutputQuantity());
        assertDecimal("100", item.getRatio());
    }

    @Test
    void finalProcessingNormalisesInputByFinalProductWeight() throws Exception {
        ApiProcessingPerformanceTotal total = dashboardService.calculateProcessingPerformanceData(
                new ApiProcessingPerformanceRequest(companyAId, null, finalProcessingActionId, null, null,
                        null, ApiAggregationTimeUnit.YEAR, null),
                owner);

        ApiProcessingPerformanceTotalItem item = total.getTotals().get(0);
        assertDecimal("25.00", item.getInputQuantity());
        assertDecimal("25.00", item.getOutputQuantity());
        assertDecimal("100", item.getRatio());
        assertEquals("DASHBOARD_BOX", total.getMeasureUnitType().getCode());
    }

    @Test
    void emptyProcessingPerformanceRangeReturnsNoTotals() throws Exception {
        ApiProcessingPerformanceTotal total = dashboardService.calculateProcessingPerformanceData(
                processingRequest(companyAId, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)),
                owner);

        assertEquals(ApiAggregationTimeUnit.YEAR, total.getUnitType());
        assertTrue(total.getTotals().isEmpty());
    }

    @Test
    void rejectsProcessingPerformanceForForeignCompany() {
        ApiException exception = assertThrows(ApiException.class, () ->
                dashboardService.calculateProcessingPerformanceData(
                        processingRequest(companyAId, null, null),
                        outsider));

        assertEquals(ApiStatus.UNAUTHORIZED, exception.getApiStatus());
    }

    @Test
    void deliveriesEndpointReturnsAggregatedDataForEnrolledUser() throws Exception {
        mockMvc.perform(get("/api/dashboard/deliveries-aggregated-data")
                        .param("companyId", String.valueOf(companyAId))
                        .param("aggregationType", "DAY")
                        .cookie(ownerSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.data.unitType").value("DAY"))
                .andExpect(jsonPath("$.data.totals.length()").value(3));
    }

    @Test
    void deliveriesEndpointReturnsForbiddenForForeignCompany() throws Exception {
        mockMvc.perform(get("/api/dashboard/deliveries-aggregated-data")
                        .param("companyId", String.valueOf(companyAId))
                        .param("aggregationType", "YEAR")
                        .cookie(outsiderSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.errorMessage").value("Unknown user company!"));
    }

    private ApiDeliveriesQueryRequest deliveryRequest(Long companyId, Long semiProductId,
                                                      LocalDate start, LocalDate end) {
        return deliveryRequest(companyId, null, null, semiProductId, start, end, null, null, null);
    }

    private ApiDeliveriesQueryRequest deliveryRequest(Long companyId, List<Long> facilityIds, Long farmerId,
                                                      Long semiProductId, LocalDate start, LocalDate end,
                                                      Boolean womenShare, Boolean organic,
                                                      Boolean priceDeterminedLater) {
        return new ApiDeliveriesQueryRequest(companyId, facilityIds, farmerId, null, semiProductId,
                womenShare, organic, priceDeterminedLater, start, end);
    }

    private ApiProcessingPerformanceRequest processingRequest(Long companyId, LocalDate start, LocalDate end) {
        return new ApiProcessingPerformanceRequest(companyId, null, processingActionId, start, end,
                null, ApiAggregationTimeUnit.YEAR, null);
    }

    private Map<String, BigDecimal> totalsByUnit(ApiDeliveriesTotal total) {
        return total.getTotals().stream().collect(Collectors.toMap(
                ApiDeliveriesTotalItem::getUnit,
                ApiDeliveriesTotalItem::getTotalQuantity));
    }

    private BigDecimal onlyTotal(ApiDeliveriesTotal total) {
        assertEquals(1, total.getTotals().size(), "expected one aggregated bucket");
        return total.getTotals().get(0).getTotalQuantity();
    }

    private void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private void purchaseOrder(Company company, SemiProduct semiProduct, MeasureUnitType measureUnitType,
                               LocalDate productionDate, String quantity) {
        purchaseOrder(company, semiProduct, measureUnitType, productionDate, quantity,
                null, null, null, null, null);
    }

    private void purchaseOrder(Company company, SemiProduct semiProduct, MeasureUnitType measureUnitType,
                               LocalDate productionDate, String quantity, Facility facility,
                               UserCustomer farmer, Boolean womenShare, Boolean organic,
                               Boolean priceDeterminedLater) {
        StockOrder order = new StockOrder();
        order.setCompany(company);
        order.setCreatedBy(ownerEntity);
        order.setUpdatedBy(ownerEntity);
        order.setSemiProduct(semiProduct);
        order.setMeasurementUnitType(measureUnitType);
        order.setFacility(facility);
        order.setProducerUserCustomer(farmer);
        order.setOrderType(OrderType.PURCHASE_ORDER);
        order.setPurchaseOrder(true);
        order.setProductionDate(productionDate);
        order.setWomenShare(womenShare);
        order.setOrganic(organic);
        order.setPriceDeterminedLater(priceDeterminedLater);
        order.setTotalQuantity(new BigDecimal(quantity));
        order.setTotalGrossQuantity(new BigDecimal(quantity));
        order.setFulfilledQuantity(new BigDecimal(quantity));
        order.setAvailableQuantity(new BigDecimal(quantity));
        order.setAvailable(true);
        em.persist(order);
    }

    private ProcessingAction action(Company company, SemiProduct input, SemiProduct output) {
        ProcessingAction action = new ProcessingAction();
        action.setCompany(company);
        action.setType(ProcessingActionType.PROCESSING);
        action.setInputSemiProduct(input);
        action.setPrefix("DASHBOARD");
        em.persist(action);

        ProcessingActionOutputSemiProduct outputMapping = new ProcessingActionOutputSemiProduct();
        outputMapping.setProcessingAction(action);
        outputMapping.setOutputSemiProduct(output);
        em.persist(outputMapping);
        action.getOutputSemiProducts().add(outputMapping);
        return action;
    }

    private ProcessingAction finalAction(Company company, SemiProduct input, FinalProduct output) {
        ProcessingAction action = new ProcessingAction();
        action.setCompany(company);
        action.setType(ProcessingActionType.FINAL_PROCESSING);
        action.setInputSemiProduct(input);
        action.setOutputFinalProduct(output);
        action.setPrefix("DASHBOARD");
        em.persist(action);
        return action;
    }

    private ProcessingOrder processingOrder(ProcessingAction action, LocalDate date) {
        ProcessingOrder order = new ProcessingOrder();
        order.setProcessingAction(action);
        order.setProcessingDate(date);
        em.persist(order);
        return order;
    }

    private void processingInput(Company company, ProcessingOrder order, String quantity) {
        Transaction transaction = new Transaction();
        transaction.setCompany(company);
        transaction.setTargetProcessingOrder(order);
        transaction.setInputQuantity(new BigDecimal(quantity));
        em.persist(transaction);
    }

    private void processingOutput(Company company, ProcessingOrder order, SemiProduct semiProduct, String quantity) {
        StockOrder output = new StockOrder();
        output.setCompany(company);
        output.setCreatedBy(ownerEntity);
        output.setUpdatedBy(ownerEntity);
        output.setProcessingOrder(order);
        output.setOrderType(OrderType.PROCESSING_ORDER);
        output.setSemiProduct(semiProduct);
        output.setMeasurementUnitType(semiProduct.getMeasurementUnitType());
        output.setTotalQuantity(new BigDecimal(quantity));
        output.setFulfilledQuantity(new BigDecimal(quantity));
        output.setAvailableQuantity(new BigDecimal(quantity));
        em.persist(output);
    }

    private void processingFinalOutput(Company company, ProcessingOrder order, FinalProduct finalProduct,
                                      String quantity) {
        StockOrder output = new StockOrder();
        output.setCompany(company);
        output.setCreatedBy(ownerEntity);
        output.setUpdatedBy(ownerEntity);
        output.setProcessingOrder(order);
        output.setOrderType(OrderType.PROCESSING_ORDER);
        output.setFinalProduct(finalProduct);
        output.setMeasurementUnitType(finalProduct.getMeasurementUnitType());
        output.setTotalQuantity(new BigDecimal(quantity));
        output.setFulfilledQuantity(new BigDecimal(quantity));
        output.setAvailableQuantity(new BigDecimal(quantity));
        em.persist(output);
    }

    private MeasureUnitType measure(String code, String label, BigDecimal weight) {
        MeasureUnitType measure = new MeasureUnitType(code, label, weight);
        em.persist(measure);
        return measure;
    }

    private SemiProduct semiProduct(String name, MeasureUnitType measureUnitType) {
        SemiProduct semiProduct = new SemiProduct();
        semiProduct.setName(name);
        semiProduct.setMeasurementUnitType(measureUnitType);
        semiProduct.setBuyable(true);
        em.persist(semiProduct);
        return semiProduct;
    }

    private FinalProduct finalProduct(String name, MeasureUnitType measureUnitType) {
        FinalProduct finalProduct = new FinalProduct();
        finalProduct.setName(name);
        finalProduct.setDescription(name);
        finalProduct.setMeasurementUnitType(measureUnitType);
        em.persist(finalProduct);
        return finalProduct;
    }

    private Facility facility(Company company, String name) {
        Facility facility = new Facility();
        facility.setName(name);
        facility.setCompany(company);
        em.persist(facility);
        return facility;
    }

    private UserCustomer farmer(Company company, String name) {
        UserCustomer farmer = new UserCustomer();
        farmer.setCompany(company);
        farmer.setType(UserCustomerType.FARMER);
        farmer.setName(name);
        em.persist(farmer);
        return farmer;
    }

    private Company company(String name) {
        Company company = new Company();
        company.setName(name);
        company.setStatus(CompanyStatus.ACTIVE);
        em.persist(company);
        return company;
    }

    private User user(String email) {
        User user = new User();
        user.setEmail(email);
        user.setName(email);
        user.setSurname("Test");
        user.setPassword("not-used-in-this-test");
        user.setRole(UserRole.USER);
        user.setStatus(UserStatus.ACTIVE);
        em.persist(user);
        return user;
    }

    private void enroll(User user, Company company) {
        CompanyUser enrollment = new CompanyUser();
        enrollment.setUser(user);
        enrollment.setCompany(company);
        enrollment.setRole(CompanyUserRole.COMPANY_ADMIN);
        em.persist(enrollment);
        company.getUsers().add(enrollment);
    }
}
