package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustment;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentType;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocation;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocationStatus;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentMethod;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.db.entities.common.Document;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.payment.Payment;
import com.abelium.inatrace.db.entities.payment.PaymentStatus;
import com.abelium.inatrace.db.entities.payment.PaymentType;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.db.entities.stockorder.enums.PreferredWayOfPayment;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdvanceAllocationApiTest extends AbstractMySqlIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager em;
    @Autowired private TokenService tokenService;
    @Autowired private ObjectMapper objectMapper;

    @Value("${INATrace.auth.accessTokenCookieName}")
    private String accessCookieName;

    private Company acme;
    private Company rival;
    private User bookkeeper;
    private User manager;
    private User accountant;
    private User admin;
    private User rivalManager;
    private UserCustomer farmer;
    private Facility collectionPoint;
    private StockOrder delivery;
    private Document receipt;
    private Cookie bookkeeperSession;
    private Cookie managerSession;
    private Cookie accountantSession;
    private Cookie adminSession;
    private Cookie rivalManagerSession;

    @BeforeEach
    void seed() {
        acme = company("Acme allocations");
        rival = company("Rival allocations");

        bookkeeper = user("allocation-bookkeeper@acme.test");
        manager = user("allocation-manager@acme.test");
        accountant = user("allocation-accountant@acme.test");
        admin = user("allocation-admin@acme.test");
        rivalManager = user("allocation-manager@rival.test");

        enroll(bookkeeper, acme, CompanyUserRole.COMPANY_USER);
        enroll(manager, acme, CompanyUserRole.MANAGER);
        enroll(accountant, acme, CompanyUserRole.ACCOUNTANT);
        enroll(admin, acme, CompanyUserRole.COMPANY_ADMIN);
        enroll(rivalManager, rival, CompanyUserRole.MANAGER);

        farmer = farmer(acme, "Allocation farmer");
        UserCustomer rivalFarmer = farmer(rival, "Rival allocation farmer");
        collectionPoint = facility(acme, "Allocation collection point");
        Facility rivalCollectionPoint = facility(rival, "Rival allocation collection point");

        receipt = new Document();
        receipt.setStorageKey("allocation-receipt-" + UUID.randomUUID());
        receipt.setName("receipt.txt");
        receipt.setContentType("text/plain");
        receipt.setSize(12L);
        em.persist(receipt);

        delivery = new StockOrder();
        delivery.setCompany(acme);
        delivery.setOrderType(OrderType.PURCHASE_ORDER);
        delivery.setProductionDate(LocalDate.of(2026, 12, 1));
        delivery.setTotalQuantity(new BigDecimal("100.00"));
        delivery.setCost(new BigDecimal("1000.00"));
        delivery.setBalance(new BigDecimal("1000.00"));
        delivery.setCurrency("NGN");
        delivery.setPreferredWayOfPayment(PreferredWayOfPayment.CASH);
        delivery.setProducerUserCustomer(farmer);
        delivery.setCreatedBy(bookkeeper);
        delivery.setUpdatedBy(bookkeeper);
        em.persist(delivery);

        bookkeeperSession = cookie(bookkeeper);
        managerSession = cookie(manager);
        accountantSession = cookie(accountant);
        adminSession = cookie(admin);
        rivalManagerSession = cookie(rivalManager);
        em.flush();
    }

    @Test
    void createsOffsetPaymentAndAllocationAndReducesBothBalances() throws Exception {
        AdvancePayment advance = confirmedAdvance("2026/2027", "1000.00", LocalDate.of(2026, 11, 1));

        MvcResult result = putPayment(bookkeeperSession, paymentBody(delivery.getId(), advance.getId(), "200.00"));
        assertEquals(200, result.getResponse().getStatus(), body(result));
        long paymentId = json(result).path("data").path("id").asLong();

        em.flush();
        em.clear();
        Payment payment = em.find(Payment.class, paymentId);
        assertNotNull(payment);
        assertEquals(PaymentType.OFFSETTING, payment.getPaymentType());
        assertEquals(0, new BigDecimal("200.00").compareTo(payment.getAmount()));
        StockOrder reloadedDelivery = em.find(StockOrder.class, delivery.getId());
        assertEquals(0, new BigDecimal("800.00").compareTo(reloadedDelivery.getBalance()));
        assertEquals(0, new BigDecimal("200.00").compareTo(reloadedDelivery.getPaid()));

        AdvanceAllocation allocation = allocationFor(paymentId).get(0);
        assertEquals(AdvanceAllocationStatus.RECORDED, allocation.getStatus());
        assertEquals(0, new BigDecimal("200.00").compareTo(allocation.getAmount()));
        assertEquals(bookkeeper.getId(), allocation.getRecordedBy().getId());

        MvcResult detail = mockMvc.perform(get("/api/chain/advance-payment/" + advance.getId())
                .cookie(accountantSession)).andReturn();
        assertEquals(0, new BigDecimal("800.00")
                .compareTo(new BigDecimal(json(detail).path("data").path("openAmount").asText())));

        MvcResult refused = mockMvc.perform(post("/api/chain/advance-allocation/" + allocation.getId() + "/confirm")
                .cookie(bookkeeperSession)).andReturn();
        assertEquals(403, refused.getResponse().getStatus(), body(refused));

        MvcResult confirmed = mockMvc.perform(post("/api/chain/advance-allocation/" + allocation.getId() + "/confirm")
                .cookie(managerSession)).andReturn();
        assertEquals(200, confirmed.getResponse().getStatus(), body(confirmed));
        assertEquals("CONFIRMED", json(confirmed).path("data").path("status").asText());
    }

    @Test
    void rejectsOverAllocationCurrencyAndPaymentAmountMismatches() throws Exception {
        AdvancePayment advance = confirmedAdvance("2026/2027", "300.00", LocalDate.of(2026, 11, 1));
        long paymentsBefore = count(Payment.class);
        long allocationsBefore = count(AdvanceAllocation.class);

        MvcResult overAdvance = putPayment(bookkeeperSession, paymentBody(delivery.getId(), advance.getId(), "400.00"));
        assertEquals(400, overAdvance.getResponse().getStatus(), body(overAdvance));

        MvcResult overDelivery = putPayment(bookkeeperSession,
                paymentBody(delivery.getId(), advance.getId(), "200.00").replace("\"amount\":200.00", "\"amount\":1200.00"));
        assertEquals(400, overDelivery.getResponse().getStatus(), body(overDelivery));

        MvcResult wrongCurrency = putPayment(bookkeeperSession,
                paymentBody(delivery.getId(), advance.getId(), "100.00").replace("\"currency\":\"NGN\"", "\"currency\":\"USD\""));
        assertEquals(400, wrongCurrency.getResponse().getStatus(), body(wrongCurrency));

        MvcResult wrongAmount = putPayment(bookkeeperSession,
                paymentBody(delivery.getId(), advance.getId(), "100.00").replace("\"amount\":100.00", "\"amount\":90.00"));
        assertEquals(400, wrongAmount.getResponse().getStatus(), body(wrongAmount));

        MvcResult wrongType = putPayment(bookkeeperSession,
                paymentBody(delivery.getId(), advance.getId(), "100.00").replace("\"paymentType\":\"OFFSETTING\"", "\"paymentType\":\"CASH\""));
        assertEquals(400, wrongType.getResponse().getStatus(), body(wrongType));

        assertEquals(paymentsBefore, count(Payment.class));
        assertEquals(allocationsBefore, count(AdvanceAllocation.class));
    }

    @Test
    void selectsOldestAdvancesAndSplitsTheDeduction() throws Exception {
        AdvancePayment older = confirmedAdvance("2025/2026", "300.00", LocalDate.of(2025, 11, 1));
        AdvancePayment newer = confirmedAdvance("2026/2027", "500.00", LocalDate.of(2026, 11, 1));

        MvcResult result = putPayment(bookkeeperSession, paymentBody(delivery.getId(), null, "600.00"));
        assertEquals(200, result.getResponse().getStatus(), body(result));
        long paymentId = json(result).path("data").path("id").asLong();

        em.flush();
        em.clear();
        List<AdvanceAllocation> allocations = allocationFor(paymentId);
        assertEquals(2, allocations.size());
        assertEquals(older.getId(), allocations.get(0).getAdvancePayment().getId());
        assertEquals(0, new BigDecimal("300.00").compareTo(allocations.get(0).getAmount()));
        assertEquals(newer.getId(), allocations.get(1).getAdvancePayment().getId());
        assertEquals(0, new BigDecimal("300.00").compareTo(allocations.get(1).getAmount()));

        assertEquals(0, new BigDecimal("200.00").compareTo(openAmount(newer.getId())));
        assertEquals(0, BigDecimal.ZERO.compareTo(openAmount(older.getId())));
    }

    @Test
    void legacyOffsetWithoutAdvanceFieldsKeepsCurrentBehaviour() throws Exception {
        long paymentsBefore = count(Payment.class);
        long allocationsBefore = count(AdvanceAllocation.class);

        MvcResult result = putPayment(bookkeeperSession, legacyPaymentBody(delivery.getId(), "100.00"));
        assertEquals(200, result.getResponse().getStatus(), body(result));

        assertEquals(paymentsBefore + 1, count(Payment.class));
        assertEquals(allocationsBefore, count(AdvanceAllocation.class));
        em.flush();
        em.clear();
        assertEquals(0, new BigDecimal("900.00").compareTo(em.find(StockOrder.class, delivery.getId()).getBalance()));
    }

    @Test
    void duplicateDeductionIsRejectedAndDeletingThePaymentRestoresTheBalance() throws Exception {
        AdvancePayment advance = confirmedAdvance("2026/2027", "1000.00", LocalDate.of(2026, 11, 1));

        MvcResult first = putPayment(bookkeeperSession, paymentBody(delivery.getId(), advance.getId(), "200.00"));
        assertEquals(200, first.getResponse().getStatus(), body(first));
        long paymentId = json(first).path("data").path("id").asLong();

        long paymentsBefore = count(Payment.class);
        MvcResult duplicate = putPayment(bookkeeperSession, paymentBody(delivery.getId(), advance.getId(), "100.00"));
        assertEquals(409, duplicate.getResponse().getStatus(), body(duplicate));
        assertEquals(paymentsBefore, count(Payment.class));

        em.flush();
        em.clear();
        MvcResult deleted = mockMvc.perform(delete("/api/chain/payment/" + paymentId)
                .cookie(bookkeeperSession)).andReturn();
        assertEquals(200, deleted.getResponse().getStatus(), body(deleted));

        em.flush();
        em.clear();
        AdvanceAllocation allocation = em.createQuery(
                        "SELECT a FROM AdvanceAllocation a WHERE a.advancePayment.id = :advanceId", AdvanceAllocation.class)
                .setParameter("advanceId", advance.getId())
                .getSingleResult();
        assertEquals(AdvanceAllocationStatus.REVERSED, allocation.getStatus());
        assertEquals(0, new BigDecimal("1000.00").compareTo(openAmount(advance.getId())));
        List<AdvanceAdjustment> adjustments = em.createQuery(
                        "SELECT a FROM AdvanceAdjustment a WHERE a.advancePayment.id = :id", AdvanceAdjustment.class)
                .setParameter("id", advance.getId())
                .getResultList();
        assertEquals(1, adjustments.size());
        assertEquals(AdvanceAdjustmentType.ALLOCATION_REVERSAL, adjustments.get(0).getType());
        assertEquals(0, new BigDecimal("-200.00").compareTo(adjustments.get(0).getAmount()));
    }

    @Test
    void allocationListAndSummaryReturnTheCompanyTotals() throws Exception {
        AdvancePayment first = confirmedAdvance("2026/2027", "1000.00", LocalDate.of(2026, 11, 1));
        AdvancePayment second = confirmedAdvance("2025/2026", "500.00", LocalDate.of(2025, 11, 1));

        putPayment(bookkeeperSession, paymentBody(delivery.getId(), first.getId(), "200.00"));
        putPayment(bookkeeperSession, paymentBody(delivery.getId(), second.getId(), "100.00"));

        MvcResult list = mockMvc.perform(get("/api/chain/advance-allocation/list/company/" + acme.getId())
                .cookie(accountantSession)).andReturn();
        assertEquals(200, list.getResponse().getStatus(), body(list));
        assertEquals(2, json(list).path("data").path("count").asInt());

        MvcResult byFarmer = getSummary("FARMER");
        assertEquals(200, byFarmer.getResponse().getStatus(), body(byFarmer));
        assertEquals(2, json(byFarmer).path("data").path("rows").size());
        assertEquals(0, new BigDecimal("1500.00")
                .compareTo(new BigDecimal(json(byFarmer).path("data").path("advanceAmount").asText())));
        assertEquals(0, new BigDecimal("300.00")
                .compareTo(new BigDecimal(json(byFarmer).path("data").path("deductedAmount").asText())));
        assertEquals(0, new BigDecimal("1200.00")
                .compareTo(new BigDecimal(json(byFarmer).path("data").path("openAmount").asText())));

        MvcResult byCollectionPoint = getSummary("COLLECTION_POINT");
        assertEquals(2, json(byCollectionPoint).path("data").path("rows").size());

        MvcResult byCompany = getSummary("COMPANY");
        assertEquals(2, json(byCompany).path("data").path("rows").size());
    }

    @Test
    void foreignTenantCannotCreateOrReadDeductions() throws Exception {
        AdvancePayment advance = confirmedAdvance("2026/2027", "1000.00", LocalDate.of(2026, 11, 1));
        long paymentsBefore = count(Payment.class);

        MvcResult refusedPayment = putPayment(rivalManagerSession, paymentBody(delivery.getId(), advance.getId(), "100.00"));
        assertEquals(403, refusedPayment.getResponse().getStatus(), body(refusedPayment));
        assertFalse(body(refusedPayment).contains("OFFSETTING"));
        assertEquals(paymentsBefore, count(Payment.class));

        MvcResult refusedList = mockMvc.perform(get("/api/chain/advance-allocation/list/company/" + acme.getId())
                .cookie(rivalManagerSession)).andReturn();
        assertEquals(403, refusedList.getResponse().getStatus(), body(refusedList));

        MvcResult refusedSummary = mockMvc.perform(get("/api/chain/advance-payment/summary/company/" + acme.getId())
                .cookie(rivalManagerSession)).andReturn();
        assertEquals(403, refusedSummary.getResponse().getStatus(), body(refusedSummary));
    }

    private MvcResult getSummary(String groupBy) throws Exception {
        return mockMvc.perform(get("/api/chain/advance-payment/summary/company/" + acme.getId())
                .queryParam("groupBy", groupBy)
                .cookie(accountantSession)).andReturn();
    }

    private MvcResult putPayment(Cookie session, String body) throws Exception {
        return mockMvc.perform(put("/api/chain/payment").cookie(session)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private String paymentBody(Long deliveryId, Long advanceId, String amount) {
        String advanceFields = advanceId != null
                ? "\"advancePaymentId\":" + advanceId + ",\"advanceAmount\":" + amount
                : "\"advancePaymentId\":null,\"advanceAmount\":" + amount;
        return """
                {"stockOrder":{"id":%d},"recipientType":"USER_CUSTOMER","recipientUserCustomer":{"id":%d},
                 "paymentPurposeType":"INVOICE_PAYMENT","paymentType":"OFFSETTING",
                 "paymentStatus":"UNCONFIRMED","amount":%s,"currency":"NGN",
                 %s,"formalCreationTime":"2026-12-01"}
                """.formatted(deliveryId, farmer.getId(), amount, advanceFields);
    }

    private String legacyPaymentBody(Long deliveryId, String amount) {
        return """
                {"stockOrder":{"id":%d},"recipientType":"USER_CUSTOMER","recipientUserCustomer":{"id":%d},
                 "paymentPurposeType":"INVOICE_PAYMENT","paymentType":"OFFSETTING",
                 "paymentStatus":"UNCONFIRMED","amount":%s,"currency":"NGN",
                 "formalCreationTime":"2026-12-01"}
                """.formatted(deliveryId, farmer.getId(), amount);
    }

    private AdvancePayment confirmedAdvance(String season, String amount, LocalDate advanceDate) {
        AdvancePayment advance = new AdvancePayment();
        advance.setPayingCompany(acme);
        advance.setFarmer(farmer);
        advance.setCollectionPoint(collectionPoint);
        advance.setSeason(season);
        advance.setPaymentMethod(AdvancePaymentMethod.CASH);
        advance.setAmount(new BigDecimal(amount));
        advance.setCurrency("NGN");
        advance.setAdvanceDate(advanceDate);
        advance.setRecordedAt(Instant.parse("2026-01-01T09:00:00Z"));
        advance.setRecordedBy(bookkeeper);
        advance.setStatus(AdvancePaymentStatus.CONFIRMED);
        advance.setActiveSeasonKey(acme.getId() + ":" + farmer.getId() + ":" + season);
        advance.setReceiptDocument(receipt);
        advance.setReceiptNumber("RECEIPT-" + season);
        advance.setReceiptUploadedAt(Instant.parse("2026-01-01T09:00:00Z"));
        advance.setConfirmedAt(Instant.parse("2026-01-02T09:00:00Z"));
        advance.setConfirmedBy(manager);
        advance.setConfirmedByCompany(acme);
        em.persist(advance);
        em.flush();
        return advance;
    }

    private List<AdvanceAllocation> allocationFor(Long paymentId) {
        return em.createQuery("SELECT a FROM AdvanceAllocation a WHERE a.payment.id = :paymentId ORDER BY a.id",
                        AdvanceAllocation.class)
                .setParameter("paymentId", paymentId)
                .getResultList();
    }

    private BigDecimal openAmount(Long advanceId) {
        AdvancePayment advance = em.find(AdvancePayment.class, advanceId);
        BigDecimal allocated = em.createQuery("SELECT COALESCE(SUM(a.amount), 0) FROM AdvanceAllocation a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed", BigDecimal.class)
                .setParameter("id", advanceId)
                .setParameter("reversed", AdvanceAllocationStatus.REVERSED)
                .getSingleResult();
        BigDecimal adjusted = em.createQuery("SELECT COALESCE(SUM(a.amount), 0) FROM AdvanceAdjustment a "
                        + "WHERE a.advancePayment.id = :id AND a.status <> :reversed "
                        + "AND a.type IN :types", BigDecimal.class)
                .setParameter("id", advanceId)
                .setParameter("reversed", com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentStatus.REVERSED)
                .setParameter("types", List.of(AdvanceAdjustmentType.ADVANCE_REVERSAL, AdvanceAdjustmentType.CORRECTION))
                .getSingleResult();
        return advance.getAmount().subtract(allocated).add(adjusted);
    }

    private long count(Class<?> entityClass) {
        em.flush();
        return em.createQuery("SELECT COUNT(e) FROM " + entityClass.getSimpleName() + " e", Long.class).getSingleResult();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(body(result));
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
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

    private void enroll(User user, Company company, CompanyUserRole role) {
        CompanyUser enrollment = new CompanyUser();
        enrollment.setUser(user);
        enrollment.setCompany(company);
        enrollment.setRole(role);
        em.persist(enrollment);
        company.getUsers().add(enrollment);
    }

    private UserCustomer farmer(Company company, String name) {
        UserCustomer farmer = new UserCustomer();
        farmer.setName(name);
        farmer.setCompany(company);
        farmer.setType(UserCustomerType.FARMER);
        em.persist(farmer);
        return farmer;
    }

    private Facility facility(Company company, String name) {
        Facility facility = new Facility();
        facility.setName(name);
        facility.setCompany(company);
        em.persist(facility);
        return facility;
    }

    private Cookie cookie(User user) {
        return new Cookie(accessCookieName, tokenService.createAccessToken(user));
    }
}
