package com.abelium.inatrace.components.processingorder;

import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.db.entities.codebook.FacilityType;
import com.abelium.inatrace.db.entities.codebook.MeasureUnitType;
import com.abelium.inatrace.db.entities.codebook.ProductType;
import com.abelium.inatrace.db.entities.codebook.SemiProduct;
import com.abelium.inatrace.db.entities.common.Address;
import com.abelium.inatrace.db.entities.common.Country;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.facility.FacilityLocation;
import com.abelium.inatrace.db.entities.processingaction.ProcessingAction;
import com.abelium.inatrace.db.entities.processingorder.ProcessingOrder;
import com.abelium.inatrace.db.entities.product.Product;
import com.abelium.inatrace.db.entities.product.ProductCompany;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.Transaction;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.db.entities.value_chain.ValueChain;
import com.abelium.inatrace.db.entities.value_chain.enums.ValueChainStatus;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.ProcessingActionType;
import com.abelium.inatrace.types.ProductCompanyType;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProcessingOrderQuantityAndTargetTest extends AbstractMySqlIntegrationTest {

    private static final BigDecimal EXPECTED_OUTPUT_PER_UNIT = new BigDecimal("0.5");

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager em;
    @Autowired private TokenService tokenService;
    @Autowired private ObjectMapper objectMapper;

    @Value("${INATrace.auth.accessTokenCookieName}")
    private String accessCookieName;

    private Long companyId;
    private Long userId;
    private Long facilityId;
    private Long sourceId;
    private Long outputSemiProductId;
    private Long processingActionId;
    private Long transferActionId;
    private Long qrActionId;
    private Cookie ownerSession;
    private Cookie outsiderSession;

    @BeforeEach
    void seed() {
        Company acme = company("Quantity test company");
        User owner = user("quantity-owner@acme.test");
        User outsider = user("quantity-outsider@outside.test");
        enroll(owner, acme);

        ProductType productType = new ProductType();
        productType.setCode("QUANTITY_TEST");
        productType.setName("Quantity test product type");
        em.persist(productType);

        ValueChain valueChain = new ValueChain();
        valueChain.setName("Quantity test value chain");
        valueChain.setDescription("Value chain for processing quantity tests");
        valueChain.setValueChainStatus(ValueChainStatus.ENABLED);
        valueChain.setProductType(productType);
        valueChain.setCreatedBy(owner);
        em.persist(valueChain);

        Product product = new Product();
        product.setName("Quantity test product");
        product.setCompany(acme);
        product.setValueChain(valueChain);
        product.setProcess(null);
        product.setResponsibility(null);
        product.setSustainability(null);
        product.setJourney(null);
        product.setSettings(null);
        product.setBusinessToCustomerSettings(null);
        em.persist(product);

        ProductCompany association = new ProductCompany();
        association.setProduct(product);
        association.setCompany(acme);
        association.setType(ProductCompanyType.OWNER);
        em.persist(association);
        product.getAssociatedCompanies().add(association);

        MeasureUnitType kg = new MeasureUnitType("QUANTITY_KG", "Quantity kilogram", BigDecimal.ONE);
        em.persist(kg);

        SemiProduct inputSemiProduct = semiProduct("Quantity input", kg);
        SemiProduct outputSemiProduct = semiProduct("Quantity output", kg);
        outputSemiProductId = outputSemiProduct.getId();

        FacilityType facilityType = new FacilityType("QUANTITY_FACILITY", "Quantity facility");
        em.persist(facilityType);
        Facility facility = facility("Quantity facility", acme, facilityType);
        facilityId = facility.getId();

        processingActionId = action(acme, ProcessingActionType.PROCESSING, inputSemiProduct,
                EXPECTED_OUTPUT_PER_UNIT).getId();
        transferActionId = action(acme, ProcessingActionType.TRANSFER, inputSemiProduct, null).getId();
        qrActionId = action(acme, ProcessingActionType.GENERATE_QR_CODE, inputSemiProduct, null).getId();

        sourceId = sourceOrder("QUANTITY-SOURCE", acme, facility, inputSemiProduct, kg, owner,
                new BigDecimal("100.00"));

        companyId = acme.getId();
        userId = owner.getId();
        ownerSession = cookie(owner);
        outsiderSession = cookie(outsider);

        em.flush();
        em.clear();
    }

    @Test
    void processingOrderPersistsQuantitiesAndYieldFlag() throws Exception {
        String target = output("OUT-45", new BigDecimal("45.00"))
                + "," + output("OUT-50", new BigDecimal("50.00"));

        MvcResult result = putProcessingOrder(processingOrderBody(processingActionId, null, null, target));

        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        long processingOrderId = responseId(result);

        StockOrder first = stockOrderByIdentifier("OUT-45");
        StockOrder second = stockOrderByIdentifier("OUT-50");
        assertNotNull(first);
        assertNotNull(second);
        assertEquals(processingOrderId, first.getProcessingOrder().getId());
        assertEquals(processingOrderId, second.getProcessingOrder().getId());
        assertFalse(first.getOutQuantityNotInRange());
        assertFalse(second.getOutQuantityNotInRange());
        assertEquals(0, new BigDecimal("45.00").compareTo(first.getTotalQuantity()));
        assertEquals(0, new BigDecimal("50.00").compareTo(second.getTotalQuantity()));

        assertEquals(1, em.createQuery(
                        "SELECT COUNT(t) FROM Transaction t WHERE t.targetProcessingOrder.id = :id", Long.class)
                .setParameter("id", processingOrderId)
                .getSingleResult());
        assertEquals(0, BigDecimal.ZERO.compareTo(sourceOrder().getAvailableQuantity()));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                em.find(StockOrder.class, sourceId).getFulfilledQuantity().subtract(
                        new BigDecimal("100.00"))));

        MvcResult getResult = mockMvc.perform(get("/api/chain/processing-order/{id}", processingOrderId)
                .cookie(ownerSession)).andReturn();
        assertEquals(200, getResult.getResponse().getStatus(), getResult.getResponse().getContentAsString());
        JsonNode targetOrders = objectMapper.readTree(getResult.getResponse().getContentAsString())
                .path("data").path("targetStockOrders");
        assertEquals(2, targetOrders.size());
        for (JsonNode targetOrder : targetOrders) {
            assertFalse(targetOrder.path("outQuantityNotInRange").asBoolean());
        }
    }

    @Test
    void outputBelowExpectedRangeIsFlagged() throws Exception {
        MvcResult result = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-30", new BigDecimal("30.00"))));

        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(stockOrderByIdentifier("OUT-30").getOutQuantityNotInRange());
    }

    @Test
    void outputAboveExpectedRangeIsFlagged() throws Exception {
        MvcResult result = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-70", new BigDecimal("70.00"))));

        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(stockOrderByIdentifier("OUT-70").getOutQuantityNotInRange());
    }

    @Test
    void updateAddsAnOutputAndRecalculatesTargetQuantities() throws Exception {
        MvcResult created = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-UPDATE", new BigDecimal("45.00"))));
        assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        long processingOrderId = responseId(created);
        StockOrder createdOutput = stockOrderByIdentifier("OUT-UPDATE");
        assertNotNull(createdOutput);
        long transactionId = em.createQuery(
                        "SELECT t.id FROM Transaction t WHERE t.targetProcessingOrder.id = :id", Long.class)
                .setParameter("id", processingOrderId)
                .getSingleResult();

        String updatedTarget = output(createdOutput.getId(), "OUT-UPDATE", new BigDecimal("50.00"))
                + "," + output("OUT-ADDED", new BigDecimal("45.00"));
        MvcResult updated = putProcessingOrder(processingOrderBody(
                processingActionId, processingOrderId, transactionId, updatedTarget));

        assertEquals(200, updated.getResponse().getStatus(), updated.getResponse().getContentAsString());
        assertEquals(0, new BigDecimal("50.00").compareTo(stockOrderByIdentifier("OUT-UPDATE").getTotalQuantity()));
        assertNotNull(stockOrderByIdentifier("OUT-ADDED"));
        assertEquals(2, em.createQuery(
                        "SELECT COUNT(so) FROM StockOrder so WHERE so.processingOrder.id = :id", Long.class)
                .setParameter("id", processingOrderId)
                .getSingleResult());
    }

    @Test
    void updateCannotReduceOutputBelowUsedQuantity() throws Exception {
        MvcResult created = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-USED", new BigDecimal("45.00"))));
        assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        long processingOrderId = responseId(created);
        StockOrder output = stockOrderByIdentifier("OUT-USED");
        Long outputId = output.getId();
        long transactionId = em.createQuery(
                        "SELECT t.id FROM Transaction t WHERE t.targetProcessingOrder.id = :id", Long.class)
                .setParameter("id", processingOrderId)
                .getSingleResult();
        markUsed(output, "45.00", "35.00");

        String updated = output(outputId, "OUT-USED", new BigDecimal("5.00"),
                new BigDecimal("45.00"), new BigDecimal("35.00"));
        MvcResult result = putProcessingOrder(processingOrderBody(
                processingActionId, processingOrderId, transactionId, updated));

        assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(result.getResponse().getContentAsString()
                .contains("Cannot reduce total quantity below already used quantity"));

        em.clear();
        StockOrder unchanged = em.find(StockOrder.class, outputId);
        assertEquals(0, new BigDecimal("45.00").compareTo(unchanged.getTotalQuantity()));
        assertEquals(0, new BigDecimal("35.00").compareTo(unchanged.getAvailableQuantity()));
    }

    @Test
    void updateAtOrAboveUsedQuantityIsAllowed() throws Exception {
        MvcResult created = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-USED-OK", new BigDecimal("45.00"))));
        assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        long processingOrderId = responseId(created);
        StockOrder output = stockOrderByIdentifier("OUT-USED-OK");
        Long outputId = output.getId();
        long transactionId = em.createQuery(
                        "SELECT t.id FROM Transaction t WHERE t.targetProcessingOrder.id = :id", Long.class)
                .setParameter("id", processingOrderId)
                .getSingleResult();
        markUsed(output, "45.00", "35.00");

        String updated = output(outputId, "OUT-USED-OK", new BigDecimal("20.00"),
                new BigDecimal("45.00"), new BigDecimal("35.00"));
        MvcResult result = putProcessingOrder(processingOrderBody(
                processingActionId, processingOrderId, transactionId, updated));

        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        em.flush();
        em.clear();
        StockOrder updatedOutput = em.find(StockOrder.class, outputId);
        assertEquals(0, new BigDecimal("20.00").compareTo(updatedOutput.getTotalQuantity()),
                "total=" + updatedOutput.getTotalQuantity());
        assertEquals(0, new BigDecimal("10.00").compareTo(updatedOutput.getAvailableQuantity()),
                "available=" + updatedOutput.getAvailableQuantity());
    }

    private void markUsed(StockOrder output, String fulfilled, String available) {
        output.setFulfilledQuantity(new BigDecimal(fulfilled));
        output.setAvailableQuantity(new BigDecimal(available));
        em.flush();
        em.clear();
    }

    @Test
    void transferRejectsMismatchedInputsAndTargets() throws Exception {
        String oneTarget = "{\"identifier\":\"TRANSFER-ONE\"}";
        String twoTargets = oneTarget + ",{\"identifier\":\"TRANSFER-TWO\"}";

        MvcResult mismatchedSize = putProcessingOrder(
                processingOrderBody(transferActionId, null, null, twoTargets));
        assertEquals(400, mismatchedSize.getResponse().getStatus(), mismatchedSize.getResponse().getContentAsString());
        assertEquals("INVALID_REQUEST", errorStatus(mismatchedSize));

        MvcResult mismatchedId = putProcessingOrder(processingOrderBody(
                transferActionId, null, null, "{\"id\":999999,\"identifier\":\"TRANSFER-ID\"}"));
        assertEquals(400, mismatchedId.getResponse().getStatus(), mismatchedId.getResponse().getContentAsString());
        assertEquals("VALIDATION_ERROR", errorStatus(mismatchedId));
        assertEquals(0, processingOrderCount());
    }

    @Test
    void generateQrCodeRejectsMultipleTargets() throws Exception {
        String twoTargets = output("QR-ONE", new BigDecimal("50.00")) + "," + output("QR-TWO", new BigDecimal("50.00"));
        MvcResult multiple = putProcessingOrder(processingOrderBody(qrActionId, null, null, twoTargets));

        assertEquals(400, multiple.getResponse().getStatus(), multiple.getResponse().getContentAsString());
        assertEquals("VALIDATION_ERROR", errorStatus(multiple));
        assertEquals(0, processingOrderCount());
    }

    @Test
    void generateQrCodeAcceptsOneTarget() throws Exception {
        MvcResult accepted = putProcessingOrder(processingOrderBody(
                qrActionId, null, null, output("QR-ACCEPTED", new BigDecimal("50.00"))));

        assertEquals(200, accepted.getResponse().getStatus(), accepted.getResponse().getContentAsString());
        assertNotNull(stockOrderByIdentifier("QR-ACCEPTED").getQrCodeTag());
    }

    @Test
    void getAndDeleteRejectOutsiderWithoutWrites() throws Exception {
        MvcResult created = putProcessingOrder(processingOrderBody(
                processingActionId, null, null, output("OUT-AUTH", new BigDecimal("50.00"))));
        assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        long processingOrderId = responseId(created);
        long processingOrdersBefore = processingOrderCount();
        long stockOrdersBefore = stockOrderCount();
        long transactionsBefore = transactionCount();

        MvcResult getResult = mockMvc.perform(get("/api/chain/processing-order/{id}", processingOrderId)
                .cookie(outsiderSession)).andReturn();
        assertEquals(403, getResult.getResponse().getStatus(), getResult.getResponse().getContentAsString());

        MvcResult deleteResult = mockMvc.perform(delete("/api/chain/processing-order/{id}", processingOrderId)
                .cookie(outsiderSession)).andReturn();
        assertEquals(403, deleteResult.getResponse().getStatus(), deleteResult.getResponse().getContentAsString());

        assertEquals(processingOrdersBefore, processingOrderCount());
        assertEquals(stockOrdersBefore, stockOrderCount());
        assertEquals(transactionsBefore, transactionCount());
        assertNotNull(stockOrderByIdentifier("OUT-AUTH"));
    }

    @Test
    void invalidInputWithoutStatusLeavesNoWrites() throws Exception {
        String target = output("OUT-ATOMIC", new BigDecimal("50.00"));
        String body = processingOrderBody(processingActionId, null, null, target)
                .replace("\"status\":\"PENDING\",", "");

        long processingOrdersBefore = processingOrderCount();
        long stockOrdersBefore = stockOrderCount();
        long transactionsBefore = transactionCount();
        MvcResult result = putProcessingOrder(body);

        assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertEquals("VALIDATION_ERROR", errorStatus(result));
        assertEquals(processingOrdersBefore, processingOrderCount());
        assertEquals(stockOrdersBefore, stockOrderCount());
        assertEquals(transactionsBefore, transactionCount());
        assertNull(stockOrderByIdentifier("OUT-ATOMIC"));
    }

    private MvcResult putProcessingOrder(String body) throws Exception {
        return mockMvc.perform(put("/api/chain/processing-order")
                        .cookie(ownerSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    private String processingOrderBody(Long actionId, Long processingOrderId, Long transactionId,
                                       String targets) {
        return processingOrderBody(actionId, processingOrderId, transactionId, targets, sourceId);
    }

    private String processingOrderBody(Long actionId, Long processingOrderId, Long transactionId,
                                       String targets, Long inputSourceId) {
        String id = processingOrderId == null ? "" : "\"id\":" + processingOrderId + ",";
        String transactionIdField = transactionId == null ? "" : "\"id\":" + transactionId + ",";

        return """
                {%s"processingAction":{"id":%d},"initiatorUserId":%d,"processingDate":"2026-11-27",
                 "inputTransactions":[{%s"company":{"id":%d},
                   "sourceStockOrder":{"id":%d,"orderType":"PURCHASE_ORDER","totalQuantity":100,
                     "fulfilledQuantity":100,"availableQuantity":100},
                   "status":"PENDING","inputQuantity":100,"outputQuantity":100}],
                 "targetStockOrders":[%s]}
                """.formatted(id, actionId, userId, transactionIdField, companyId, inputSourceId, targets);
    }

    private String output(String identifier, BigDecimal quantity) {
        return output(null, identifier, quantity);
    }

    private String output(Long id, String identifier, BigDecimal quantity) {
        return output(id, identifier, quantity, outputSemiProductId);
    }

    private String output(Long id, String identifier, BigDecimal quantity, Long semiProductId) {
        return output(id, identifier, quantity, quantity, quantity, semiProductId);
    }

    private String output(Long id, String identifier, BigDecimal total, BigDecimal fulfilled,
                          BigDecimal available) {
        return output(id, identifier, total, fulfilled, available, outputSemiProductId);
    }

    private String output(Long id, String identifier, BigDecimal total, BigDecimal fulfilled,
                          BigDecimal available, Long semiProductId) {
        String idField = id == null ? "" : "\"id\":" + id + ",";
        return """
                {%s"identifier":"%s","orderType":"PROCESSING_ORDER","company":{"id":%d},
                 "facility":{"id":%d},"semiProduct":{"id":%d},
                 "totalQuantity":%s,"fulfilledQuantity":%s,"availableQuantity":%s}
                """.formatted(idField, identifier, companyId, facilityId, semiProductId,
                total.toPlainString(), fulfilled.toPlainString(), available.toPlainString());
    }

    private Long responseId(MvcResult result) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("id").asLong();
    }

    private String errorStatus(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("status").asText();
    }

    private StockOrder sourceOrder() {
        em.flush();
        return em.find(StockOrder.class, sourceId);
    }

    private long processingOrderCount() {
        em.flush();
        return em.createQuery("SELECT COUNT(po) FROM ProcessingOrder po "
                        + "WHERE po.processingAction.company.id = :companyId", Long.class)
                .setParameter("companyId", companyId)
                .getSingleResult();
    }

    private long stockOrderCount() {
        em.flush();
        return em.createQuery("SELECT COUNT(so) FROM StockOrder so "
                        + "WHERE so.company.id = :companyId", Long.class)
                .setParameter("companyId", companyId)
                .getSingleResult();
    }

    private long transactionCount() {
        em.flush();
        return em.createQuery("SELECT COUNT(t) FROM Transaction t "
                        + "WHERE t.sourceStockOrder.company.id = :companyId "
                        + "OR t.targetProcessingOrder.processingAction.company.id = :companyId", Long.class)
                .setParameter("companyId", companyId)
                .getSingleResult();
    }

    private StockOrder stockOrderByIdentifier(String identifier) {
        em.flush();
        List<StockOrder> results = em.createQuery(
                        "SELECT so FROM StockOrder so WHERE so.identifier = :identifier", StockOrder.class)
                .setParameter("identifier", identifier)
                .getResultList();
        return results.isEmpty() ? null : results.get(0);
    }

    private ProcessingAction action(Company company, ProcessingActionType type, SemiProduct input,
                                    BigDecimal expectedOutputPerUnit) {
        ProcessingAction action = new ProcessingAction();
        action.setCompany(company);
        action.setType(type);
        action.setInputSemiProduct(input);
        action.setPrefix("QUANTITY-" + type.name());
        if (expectedOutputPerUnit != null) {
            action.setEstimatedOutputQuantityPerUnit(expectedOutputPerUnit);
            action.setRepackedOutputFinalProducts(false);
        }
        em.persist(action);
        return action;
    }

    private Long sourceOrder(String identifier, Company company, Facility facility, SemiProduct semiProduct,
                             MeasureUnitType measureUnitType, User createdBy, BigDecimal quantity) {
        StockOrder order = new StockOrder();
        order.setCompany(company);
        order.setFacility(facility);
        order.setSemiProduct(semiProduct);
        order.setMeasurementUnitType(measureUnitType);
        order.setCreatedBy(createdBy);
        order.setIdentifier(identifier);
        order.setOrderType(OrderType.PURCHASE_ORDER);
        order.setPurchaseOrder(true);
        order.setAvailable(true);
        order.setTotalQuantity(quantity);
        order.setTotalGrossQuantity(quantity);
        order.setFulfilledQuantity(quantity);
        order.setAvailableQuantity(quantity);
        order.setProductionDate(LocalDate.of(2026, 11, 1));
        em.persist(order);
        return order.getId();
    }

    private SemiProduct semiProduct(String name, MeasureUnitType measureUnitType) {
        SemiProduct semiProduct = new SemiProduct();
        semiProduct.setName(name);
        semiProduct.setMeasurementUnitType(measureUnitType);
        semiProduct.setBuyable(true);
        em.persist(semiProduct);
        return semiProduct;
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

    private Cookie cookie(User user) {
        return new Cookie(accessCookieName, tokenService.createAccessToken(user));
    }

    private Facility facility(String name, Company company, FacilityType facilityType) {
        Facility facility = new Facility();
        facility.setName(name);
        facility.setCompany(company);
        facility.setFacilityType(facilityType);
        facility.setIsCollectionFacility(true);
        facility.setIsDeactivated(false);
        facility.setIsPublic(true);
        Country country = new Country();
        country.setCode("XQ");
        country.setName("Quantity test country");
        em.persist(country);
        Address address = new Address();
        address.setCountry(country);
        address.setAddress("Quantity facility address");
        FacilityLocation location = new FacilityLocation();
        location.setAddress(address);
        location.setLatitude(0.0);
        location.setLongitude(0.0);
        em.persist(location);
        facility.setFacilityLocation(location);
        em.persist(facility);
        return facility;
    }
}
