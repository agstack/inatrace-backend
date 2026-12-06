package com.abelium.inatrace.components.processingorder;

import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.db.entities.codebook.FacilityType;
import com.abelium.inatrace.db.entities.codebook.MeasureUnitType;
import com.abelium.inatrace.db.entities.codebook.ProductType;
import com.abelium.inatrace.db.entities.codebook.SemiProduct;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.processingaction.ProcessingAction;
import com.abelium.inatrace.db.entities.product.Product;
import com.abelium.inatrace.db.entities.product.ProductCompany;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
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
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Late validation failures happen after the service has created an input
 * transaction, so they must be verified without a surrounding test transaction.
 * Fixtures are committed and removed explicitly; otherwise the test transaction
 * would keep the partial writes visible and hide a missing rollback.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProcessingOrderQuantityAtomicityTest extends AbstractMySqlIntegrationTest {

    private static final String PRODUCT_TYPE_CODE = "ATOMICITY_TEST";
    private static final String FACILITY_TYPE_CODE = "ATOMICITY_FACILITY";
    private static final String MEASURE_PREFIX = "ATOMICITY_";
    private static final List<String> MEASURE_CODES = List.of(
            "ATOMICITY_KG", "ATOMICITY_NO_WEIGHT", "ATOMICITY_ZERO_WEIGHT");
    private static final List<String> SEMI_PRODUCT_NAMES = List.of(
            "Atomicity input", "Atomicity output", "Atomicity no input weight",
            "Atomicity valid output", "Atomicity valid input", "Atomicity zero output weight");

    @Autowired private MockMvc mockMvc;
    @Autowired private TokenService tokenService;
    @Autowired private PlatformTransactionManager txManager;
    @PersistenceContext private EntityManager em;

    @Value("${INATrace.auth.accessTokenCookieName}")
    private String accessCookieName;

    private Fixture fixture;

    @BeforeEach
    void seed() {
        fixture = tx().execute(status -> {
            Company company = company("Atomicity company");
            User owner = user("atomicity-owner@acme.test");
            enroll(owner, company);

            ProductType productType = new ProductType();
            productType.setCode(PRODUCT_TYPE_CODE);
            productType.setName("Atomicity product type");
            em.persist(productType);

            ValueChain valueChain = new ValueChain();
            valueChain.setName("Atomicity value chain");
            valueChain.setDescription("Value chain for processing atomicity tests");
            valueChain.setValueChainStatus(ValueChainStatus.ENABLED);
            valueChain.setProductType(productType);
            valueChain.setCreatedBy(owner);
            em.persist(valueChain);

            Product product = product(company, valueChain);

            MeasureUnitType kg = measure("KG", "Atomicity kilogram", BigDecimal.ONE);
            MeasureUnitType noWeight = measure("NO_WEIGHT", "Atomicity no weight", null);
            MeasureUnitType zeroWeight = measure("ZERO_WEIGHT", "Atomicity zero weight", BigDecimal.ZERO);

            SemiProduct input = semiProduct("Atomicity input", kg);
            SemiProduct output = semiProduct("Atomicity output", kg);
            SemiProduct noInputWeight = semiProduct("Atomicity no input weight", noWeight);
            SemiProduct noInputOutput = semiProduct("Atomicity valid output", kg);
            SemiProduct validInput = semiProduct("Atomicity valid input", kg);
            SemiProduct zeroOutputWeight = semiProduct("Atomicity zero output weight", zeroWeight);

            FacilityType facilityType = new FacilityType(FACILITY_TYPE_CODE, "Atomicity facility");
            em.persist(facilityType);
            Facility facility = facility("Atomicity facility", company, facilityType);

            ProcessingAction action = action(company, ProcessingActionType.PROCESSING, input);
            Long source = sourceOrder("ATOMICITY-SOURCE", company, facility, input, kg, owner);

            ProcessingAction noInputAction = action(company, ProcessingActionType.PROCESSING, noInputWeight);
            Long noInputSource = sourceOrder("ATOMICITY-NO-INPUT", company, facility, noInputWeight, noWeight, owner);

            ProcessingAction zeroOutputAction = action(company, ProcessingActionType.PROCESSING, validInput);
            Long zeroOutputSource = sourceOrder("ATOMICITY-ZERO-OUTPUT", company, facility, validInput, kg, owner);

            ProcessingAction qrAction = action(company, ProcessingActionType.GENERATE_QR_CODE, input);

            return new Fixture(company.getId(), facility.getId(), owner.getId(),
                    source, output.getId(),
                    noInputAction.getId(), noInputSource, noInputOutput.getId(),
                    zeroOutputAction.getId(), zeroOutputSource, zeroOutputWeight.getId(),
                    qrAction.getId(), cookie(owner));
        });
    }

    @AfterEach
    void cleanup() {
        if (fixture == null) {
            return;
        }
        tx().executeWithoutResult(status -> {
            Long companyId = fixture.companyId();
            em.createQuery("DELETE FROM Transaction t WHERE t.sourceStockOrder.company.id = :companyId "
                            + "OR t.targetProcessingOrder.processingAction.company.id = :companyId")
                    .setParameter("companyId", companyId)
                    .executeUpdate();
            em.createQuery("DELETE FROM StockOrder so WHERE so.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM ProcessingOrder po WHERE po.processingAction.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM ProcessingAction pa WHERE pa.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM Facility f WHERE f.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM ProductCompany pc WHERE pc.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM Product p WHERE p.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM ValueChain v WHERE v.productType.code = :code")
                    .setParameter("code", PRODUCT_TYPE_CODE).executeUpdate();
            em.createQuery("DELETE FROM ProductType pt WHERE pt.code = :code")
                    .setParameter("code", PRODUCT_TYPE_CODE).executeUpdate();
            em.createQuery("DELETE FROM SemiProduct sp WHERE sp.name IN :names")
                    .setParameter("names", SEMI_PRODUCT_NAMES).executeUpdate();
            em.createQuery("DELETE FROM MeasureUnitType m WHERE m.code IN :codes")
                    .setParameter("codes", MEASURE_CODES).executeUpdate();
            em.createQuery("DELETE FROM FacilityType ft WHERE ft.code = :code")
                    .setParameter("code", FACILITY_TYPE_CODE).executeUpdate();
            em.createQuery("DELETE FROM CompanyUser cu WHERE cu.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM User u WHERE u.id = :userId")
                    .setParameter("userId", fixture.userId()).executeUpdate();
            em.createQuery("DELETE FROM Company c WHERE c.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
        });
        fixture = null;
    }

    @Test
    void missingInputUnitWeightRollsBackTheRequest() throws Exception {
        Counts before = counts();
        BigDecimal availableBefore = sourceAvailable(fixture.noInputSourceId());

        MvcResult result = putProcessingOrder(processingOrderBody(fixture.noInputActionId(), fixture.noInputSourceId(),
                output("ATOMICITY-OUT-NO-INPUT", fixture.validOutputSemiProductId(), 50)));

        assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(result.getResponse().getContentAsString()
                .contains("Processing yield requires positive weights for input and output units"));

        assertRolledBack(before, fixture.noInputSourceId(), availableBefore);
    }

    @Test
    void zeroOutputUnitWeightRollsBackTheRequest() throws Exception {
        Counts before = counts();
        BigDecimal availableBefore = sourceAvailable(fixture.zeroOutputSourceId());

        MvcResult result = putProcessingOrder(processingOrderBody(fixture.zeroOutputActionId(), fixture.zeroOutputSourceId(),
                output("ATOMICITY-OUT-ZERO-WEIGHT", fixture.zeroOutputSemiProductId(), 50)));

        assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(result.getResponse().getContentAsString()
                .contains("Processing yield requires positive weights for input and output units"));

        assertRolledBack(before, fixture.zeroOutputSourceId(), availableBefore);
    }

    @Test
    void existingQrTagRollsBackTheRequest() throws Exception {
        tx().executeWithoutResult(status -> em.find(StockOrder.class, fixture.sourceId())
                .setQrCodeTag("ATOMICITY-EXISTING-QR"));
        Counts before = counts();
        BigDecimal availableBefore = sourceAvailable(fixture.sourceId());

        MvcResult result = putProcessingOrder(processingOrderBody(fixture.qrActionId(), fixture.sourceId(),
                output("ATOMICITY-QR", fixture.outputSemiProductId(), 50)));

        assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertTrue(result.getResponse().getContentAsString().contains("already generated QR code tag"));

        assertRolledBack(before, fixture.sourceId(), availableBefore);
    }

    private void assertRolledBack(Counts before, Long sourceId, BigDecimal availableBefore) {
        Counts after = counts();
        assertEquals(before.processingOrders(), after.processingOrders());
        assertEquals(before.stockOrders(), after.stockOrders());
        assertEquals(before.transactions(), after.transactions());
        assertEquals(0, availableBefore.compareTo(sourceAvailable(sourceId)));
        assertEquals(0L, after.processingOrders());
        assertEquals(0L, after.transactions());
    }

    private Counts counts() {
        Long companyId = fixture.companyId();
        return tx().execute(status -> new Counts(
                em.createQuery("SELECT COUNT(po) FROM ProcessingOrder po "
                                + "WHERE po.processingAction.company.id = :companyId", Long.class)
                        .setParameter("companyId", companyId).getSingleResult(),
                em.createQuery("SELECT COUNT(so) FROM StockOrder so "
                                + "WHERE so.company.id = :companyId", Long.class)
                        .setParameter("companyId", companyId).getSingleResult(),
                em.createQuery("SELECT COUNT(t) FROM Transaction t "
                                + "WHERE t.sourceStockOrder.company.id = :companyId "
                                + "OR t.targetProcessingOrder.processingAction.company.id = :companyId",
                        Long.class)
                        .setParameter("companyId", companyId).getSingleResult()));
    }

    private BigDecimal sourceAvailable(Long sourceId) {
        return tx().execute(status -> em.find(StockOrder.class, sourceId).getAvailableQuantity());
    }

    private MvcResult putProcessingOrder(String body) throws Exception {
        return mockMvc.perform(put("/api/chain/processing-order")
                        .cookie(fixture.ownerSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    private String processingOrderBody(Long actionId, Long sourceId, String target) {
        return """
                {"processingAction":{"id":%d},"initiatorUserId":%d,"processingDate":"2026-12-06",
                 "inputTransactions":[{"company":{"id":%d},
                   "sourceStockOrder":{"id":%d,"orderType":"PURCHASE_ORDER","totalQuantity":100,
                     "fulfilledQuantity":100,"availableQuantity":100},
                   "status":"PENDING","inputQuantity":100,"outputQuantity":100}],
                 "targetStockOrders":[%s]}
                """.formatted(actionId, fixture.userId(), fixture.companyId(), sourceId, target);
    }

    private String output(String identifier, Long semiProductId, int quantity) {
        return """
                {"identifier":"%s","orderType":"PROCESSING_ORDER","company":{"id":%d},
                 "facility":{"id":%d},"semiProduct":{"id":%d},
                 "totalQuantity":%d,"fulfilledQuantity":%d,"availableQuantity":%d}
                """.formatted(identifier, fixture.companyId(), fixture.facilityId(), semiProductId,
                quantity, quantity, quantity);
    }

    private ProcessingAction action(Company company, ProcessingActionType type, SemiProduct input) {
        ProcessingAction action = new ProcessingAction();
        action.setCompany(company);
        action.setType(type);
        action.setInputSemiProduct(input);
        action.setPrefix("ATOMICITY-" + type.name());
        if (type == ProcessingActionType.PROCESSING) {
            action.setEstimatedOutputQuantityPerUnit(new BigDecimal("0.5"));
            action.setRepackedOutputFinalProducts(false);
        }
        em.persist(action);
        return action;
    }

    private Long sourceOrder(String identifier, Company company, Facility facility, SemiProduct semiProduct,
                             MeasureUnitType measureUnitType, User createdBy) {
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
        order.setTotalQuantity(new BigDecimal("100.00"));
        order.setTotalGrossQuantity(new BigDecimal("100.00"));
        order.setFulfilledQuantity(new BigDecimal("100.00"));
        order.setAvailableQuantity(new BigDecimal("100.00"));
        order.setProductionDate(LocalDate.of(2026, 12, 1));
        em.persist(order);
        return order.getId();
    }

    private Product product(Company company, ValueChain valueChain) {
        Product product = new Product();
        product.setName("Atomicity product");
        product.setCompany(company);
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
        association.setCompany(company);
        association.setType(ProductCompanyType.OWNER);
        em.persist(association);
        product.getAssociatedCompanies().add(association);
        return product;
    }

    private MeasureUnitType measure(String suffix, String label, BigDecimal weight) {
        MeasureUnitType measure = new MeasureUnitType(MEASURE_PREFIX + suffix, label, weight);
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
        em.persist(facility);
        return facility;
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    private record Counts(long processingOrders, long stockOrders, long transactions) {
    }

    private record Fixture(Long companyId, Long facilityId, Long userId,
                           Long sourceId, Long outputSemiProductId,
                           Long noInputActionId, Long noInputSourceId, Long validOutputSemiProductId,
                           Long zeroOutputActionId, Long zeroOutputSourceId, Long zeroOutputSemiProductId,
                           Long qrActionId, Cookie ownerSession) {
    }
}
