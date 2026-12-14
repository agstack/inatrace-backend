package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.db.entities.common.Document;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdvancePaymentApiTest extends AbstractMySqlIntegrationTest {

    private static final String RECEIPT_MARKER = "ADVANCE-RECEIPT-ONLY";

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
    private UserCustomer rivalFarmer;
    private Facility collectionPoint;
    private Facility rivalCollectionPoint;
    private Document receipt;
    private Cookie bookkeeperSession;
    private Cookie managerSession;
    private Cookie accountantSession;
    private Cookie adminSession;
    private Cookie rivalManagerSession;

    @BeforeEach
    void seed() {
        acme = company("Acme advances");
        rival = company("Rival advances");

        bookkeeper = user("advance-bookkeeper@acme.test");
        manager = user("advance-manager@acme.test");
        accountant = user("advance-accountant@acme.test");
        admin = user("advance-admin@acme.test");
        rivalManager = user("advance-manager@rival.test");

        enroll(bookkeeper, acme, CompanyUserRole.COMPANY_USER);
        enroll(manager, acme, CompanyUserRole.MANAGER);
        enroll(accountant, acme, CompanyUserRole.ACCOUNTANT);
        enroll(admin, acme, CompanyUserRole.COMPANY_ADMIN);
        enroll(rivalManager, rival, CompanyUserRole.MANAGER);

        farmer = farmer(acme, "Acme farmer");
        rivalFarmer = farmer(rival, "Rival farmer");
        collectionPoint = facility(acme, "Acme collection point");
        rivalCollectionPoint = facility(rival, "Rival collection point");

        receipt = new Document();
        receipt.setStorageKey("advance-receipt-" + UUID.randomUUID());
        receipt.setName("receipt.txt");
        receipt.setContentType("text/plain");
        receipt.setSize(12L);
        em.persist(receipt);

        bookkeeperSession = cookie(bookkeeper);
        managerSession = cookie(manager);
        accountantSession = cookie(accountant);
        adminSession = cookie(admin);
        rivalManagerSession = cookie(rivalManager);
        em.flush();
    }

    @Test
    void recordsAReceiptAndConfirmsOnlyWithManagerPermission() throws Exception {
        MvcResult created = putAdvance(bookkeeperSession, advanceBody("2026/2027", "1000.00", RECEIPT_MARKER));
        assertEquals(200, created.getResponse().getStatus(), body(created));
        JsonNode createdBody = json(created);
        assertEquals("RECORDED", createdBody.path("data").path("status").asText());
        assertEquals(1000.00, createdBody.path("data").path("openAmount").asDouble(), 0.001);
        long advanceId = createdBody.path("data").path("id").asLong();

        MvcResult refusedWithoutReceipt = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(managerSession)).andReturn();
        assertEquals(400, refusedWithoutReceipt.getResponse().getStatus(), body(refusedWithoutReceipt));
        assertEquals("VALIDATION_ERROR", json(refusedWithoutReceipt).path("status").asText());
        em.flush();
        em.clear();
        assertEquals(AdvancePaymentStatus.RECORDED, em.find(AdvancePayment.class, advanceId).getStatus());

        MvcResult receiptAttached = putAdvance(bookkeeperSession,
                updateBody(advanceId, "1000.00", receiptDocumentJson()));
        assertEquals(200, receiptAttached.getResponse().getStatus(), body(receiptAttached));
        JsonNode attachedBody = json(receiptAttached);
        assertFalse(attachedBody.path("data").path("receiptUploadedAt").isNull(), body(receiptAttached));

        MvcResult refusedBookkeeper = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(bookkeeperSession)).andReturn();
        assertEquals(403, refusedBookkeeper.getResponse().getStatus(), body(refusedBookkeeper));

        MvcResult refusedAccountant = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(accountantSession)).andReturn();
        assertEquals(403, refusedAccountant.getResponse().getStatus(), body(refusedAccountant));

        MvcResult confirmed = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(managerSession)).andReturn();
        assertEquals(200, confirmed.getResponse().getStatus(), body(confirmed));
        JsonNode confirmedBody = json(confirmed);
        assertEquals("CONFIRMED", confirmedBody.path("data").path("status").asText());
        assertEquals(manager.getId(), confirmedBody.path("data").path("confirmedBy").path("id").asLong());
        assertEquals(1000.00, confirmedBody.path("data").path("openAmount").asDouble(), 0.001);

        MvcResult read = mockMvc.perform(get("/api/chain/advance-payment/" + advanceId)
                .cookie(accountantSession)).andReturn();
        assertEquals(200, read.getResponse().getStatus(), body(read));
        assertEquals("CONFIRMED", json(read).path("data").path("status").asText());
    }

    @Test
    void tenantAndAnonymousRequestsDoNotLeakTheAdvance() throws Exception {
        MvcResult created = putAdvance(bookkeeperSession, advanceBody("2026/2027", "1000.00", RECEIPT_MARKER));
        assertEquals(200, created.getResponse().getStatus(), body(created));
        long advanceId = json(created).path("data").path("id").asLong();

        assertRefusedGet("/api/chain/advance-payment/" + advanceId, rivalManagerSession);
        assertRefusedGet("/api/chain/advance-payment/list/company/" + acme.getId(), rivalManagerSession);
        assertRefusedGet("/api/chain/advance-payment/" + advanceId, null);

        MvcResult refusedConfirm = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(rivalManagerSession)).andReturn();
        assertEquals(403, refusedConfirm.getResponse().getStatus(), body(refusedConfirm));
        assertFalse(body(refusedConfirm).contains(RECEIPT_MARKER));

        MvcResult refusedAdjustment = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/adjustment")
                        .cookie(rivalManagerSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"ADVANCE_REVERSAL","amount":-1000.00,"reason":"Rival attempt"}
                                """))
                .andReturn();
        assertEquals(403, refusedAdjustment.getResponse().getStatus(), body(refusedAdjustment));

        em.flush();
        em.clear();
        assertEquals(AdvancePaymentStatus.RECORDED, em.find(AdvancePayment.class, advanceId).getStatus());
    }

    @Test
    void rejectsSecondActiveAdvanceForTheSameFarmerAndSeason() throws Exception {
        createAdvance(bookkeeperSession, "2026/2027", "1000.00");

        MvcResult duplicate = putAdvance(bookkeeperSession, advanceBody("2026/2027", "500.00", "SECOND-ONLY"));
        assertEquals(409, duplicate.getResponse().getStatus(), body(duplicate));
        assertEquals("CONFLICT", json(duplicate).path("status").asText());
        assertFalse(body(duplicate).contains("SECOND-ONLY"));

        createAdvance(bookkeeperSession, "2027/2028", "500.00");
        assertEquals(2, advanceCount());
    }

    @Test
    void validatesSeasonCurrencyAndTenantReferences() throws Exception {
        MvcResult nonConsecutive = putAdvance(bookkeeperSession,
                advanceBody("2026/2028", "1000.00", "SEASON-ONLY"));
        assertEquals(400, nonConsecutive.getResponse().getStatus(), body(nonConsecutive));
        assertTrue(body(nonConsecutive).contains("consecutive"));

        MvcResult invalidFormat = putAdvance(bookkeeperSession,
                advanceBody("harvest-2026", "1000.00", "SEASON-ONLY"));
        assertEquals(400, invalidFormat.getResponse().getStatus(), body(invalidFormat));

        createAdvance(bookkeeperSession, "2026", "1000.00");

        MvcResult foreignFarmer = putAdvance(bookkeeperSession,
                advanceBodyWith("2027/2028", "1000.00", "TENANT-ONLY", rivalFarmer.getId(), collectionPoint.getId(), "NGN"));
        assertEquals(403, foreignFarmer.getResponse().getStatus(), body(foreignFarmer));
        assertFalse(body(foreignFarmer).contains("TENANT-ONLY"));

        MvcResult foreignCollectionPoint = putAdvance(bookkeeperSession,
                advanceBodyWith("2027/2028", "1000.00", "TENANT-ONLY", farmer.getId(), rivalCollectionPoint.getId(), "NGN"));
        assertEquals(403, foreignCollectionPoint.getResponse().getStatus(), body(foreignCollectionPoint));

        MvcResult invalidCurrency = putAdvance(bookkeeperSession,
                advanceBodyWith("2027/2028", "1000.00", "CURRENCY-ONLY", farmer.getId(), collectionPoint.getId(), "NG"));
        assertEquals(400, invalidCurrency.getResponse().getStatus(), body(invalidCurrency));

        assertEquals(1, advanceCount());
    }

    @Test
    void recordedAdvanceCanBeEditedButConfirmedAdvanceCannot() throws Exception {
        long recordedId = createAdvance(bookkeeperSession, "2026/2027", "1000.00");
        MvcResult edited = putAdvance(bookkeeperSession, updateBody(recordedId, "1200.00", null));
        assertEquals(200, edited.getResponse().getStatus(), body(edited));
        assertEquals(1200.00, json(edited).path("data").path("openAmount").asDouble(), 0.001);

        MvcResult confirmed = putAdvance(bookkeeperSession, updateBody(recordedId, "1200.00", receiptDocumentJson()));
        assertEquals(200, confirmed.getResponse().getStatus(), body(confirmed));
        mockMvc.perform(post("/api/chain/advance-payment/" + recordedId + "/confirm").cookie(managerSession))
                .andReturn();

        MvcResult refused = putAdvance(bookkeeperSession, updateBody(recordedId, "1500.00", null));
        assertEquals(400, refused.getResponse().getStatus(), body(refused));
        em.flush();
        em.clear();
        assertEquals(0, new BigDecimal("1200.00").compareTo(em.find(AdvancePayment.class, recordedId).getAmount()));
    }

    @Test
    void bookkeeperRecordsReversalAndManagerApprovesIt() throws Exception {
        long advanceId = createAdvance(bookkeeperSession, "2026/2027", "1000.00");
        putAdvance(bookkeeperSession, updateBody(advanceId, "1000.00", receiptDocumentJson()));
        mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm").cookie(managerSession))
                .andReturn();

        MvcResult recorded = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/adjustment")
                        .cookie(bookkeeperSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"ADVANCE_REVERSAL","amount":-1000.00,"reason":"Farmer did not plant"}
                                """))
                .andReturn();
        assertEquals(200, recorded.getResponse().getStatus(), body(recorded));
        long adjustmentId = json(recorded).path("data").path("id").asLong();
        assertEquals("RECORDED", json(recorded).path("data").path("status").asText());

        MvcResult detailBeforeApproval = mockMvc.perform(get("/api/chain/advance-payment/" + advanceId)
                .cookie(accountantSession)).andReturn();
        assertEquals(0.00, json(detailBeforeApproval).path("data").path("openAmount").asDouble(), 0.001);
        assertEquals("CONFIRMED", json(detailBeforeApproval).path("data").path("status").asText());

        MvcResult refusedApproval = mockMvc.perform(post("/api/chain/advance-payment/adjustment/" + adjustmentId + "/confirm")
                .cookie(bookkeeperSession)).andReturn();
        assertEquals(403, refusedApproval.getResponse().getStatus(), body(refusedApproval));

        MvcResult refusedAccountantApproval = mockMvc.perform(post("/api/chain/advance-payment/adjustment/" + adjustmentId + "/confirm")
                .cookie(accountantSession)).andReturn();
        assertEquals(403, refusedAccountantApproval.getResponse().getStatus(), body(refusedAccountantApproval));

        MvcResult approved = mockMvc.perform(post("/api/chain/advance-payment/adjustment/" + adjustmentId + "/confirm")
                .cookie(managerSession)).andReturn();
        assertEquals(200, approved.getResponse().getStatus(), body(approved));
        assertEquals("CONFIRMED", json(approved).path("data").path("status").asText());
        assertEquals(manager.getId(), json(approved).path("data").path("approvedBy").path("id").asLong());

        MvcResult detailAfterApproval = mockMvc.perform(get("/api/chain/advance-payment/" + advanceId)
                .cookie(accountantSession)).andReturn();
        assertEquals("REVERSED", json(detailAfterApproval).path("data").path("status").asText());

        createAdvance(bookkeeperSession, "2026/2027", "700.00");
        assertEquals(2, advanceCount());
    }

    @Test
    void correctionChangesOpenAmountWithoutClosingTheAdvance() throws Exception {
        long advanceId = createAdvance(bookkeeperSession, "2026/2027", "1000.00");

        MvcResult recorded = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/adjustment")
                        .cookie(bookkeeperSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CORRECTION","amount":-100.00,"reason":"Receipt correction"}
                                """))
                .andReturn();
        assertEquals(200, recorded.getResponse().getStatus(), body(recorded));

        MvcResult detail = mockMvc.perform(get("/api/chain/advance-payment/" + advanceId)
                .cookie(accountantSession)).andReturn();
        assertEquals(900.00, json(detail).path("data").path("openAmount").asDouble(), 0.001);
        assertEquals(-100.00, json(detail).path("data").path("adjustedAmount").asDouble(), 0.001);
        assertEquals(1, json(detail).path("data").path("adjustments").size());

        MvcResult tooHigh = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/adjustment")
                        .cookie(bookkeeperSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CORRECTION","amount":200.00,"reason":"Restore too much"}
                                """))
                .andReturn();
        assertEquals(400, tooHigh.getResponse().getStatus(), body(tooHigh));

        MvcResult closesAdvance = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/adjustment")
                        .cookie(bookkeeperSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CORRECTION","amount":-900.00,"reason":"Close with correction"}
                                """))
                .andReturn();
        assertEquals(400, closesAdvance.getResponse().getStatus(), body(closesAdvance));

        MvcResult editAfterCorrection = putAdvance(bookkeeperSession, updateBody(advanceId, "1100.00", null));
        assertEquals(400, editAfterCorrection.getResponse().getStatus(), body(editAfterCorrection));
    }

    @Test
    void companyListFiltersBySeasonStatusFarmerAndCollectionPoint() throws Exception {
        createAdvance(bookkeeperSession, "2026/2027", "1000.00");
        createAdvance(bookkeeperSession, "2027/2028", "500.00");

        MvcResult all = mockMvc.perform(get("/api/chain/advance-payment/list/company/" + acme.getId())
                .cookie(accountantSession)).andReturn();
        assertEquals(200, all.getResponse().getStatus(), body(all));
        assertEquals(2, json(all).path("data").path("count").asInt());

        MvcResult bySeason = mockMvc.perform(get("/api/chain/advance-payment/list/company/" + acme.getId())
                .queryParam("season", "2026/2027").cookie(accountantSession)).andReturn();
        assertEquals(1, json(bySeason).path("data").path("count").asInt());

        MvcResult byFarmer = mockMvc.perform(get("/api/chain/advance-payment/list/company/" + acme.getId())
                .queryParam("farmerId", farmer.getId().toString()).cookie(accountantSession)).andReturn();
        assertEquals(2, json(byFarmer).path("data").path("count").asInt());

        MvcResult byCollectionPoint = mockMvc.perform(get("/api/chain/advance-payment/list/company/" + acme.getId())
                .queryParam("collectionPointId", collectionPoint.getId().toString()).cookie(accountantSession)).andReturn();
        assertEquals(2, json(byCollectionPoint).path("data").path("count").asInt());

        MvcResult byStatus = mockMvc.perform(get("/api/chain/advance-payment/list/company/" + acme.getId())
                .queryParam("status", "RECORDED").cookie(accountantSession)).andReturn();
        assertEquals(2, json(byStatus).path("data").path("count").asInt());
    }

    @Test
    void adminCanConfirmAndAllRolesCanRead() throws Exception {
        long advanceId = createAdvance(bookkeeperSession, "2026/2027", "1000.00");
        putAdvance(bookkeeperSession, updateBody(advanceId, "1000.00", receiptDocumentJson()));

        for (Cookie session : new Cookie[]{bookkeeperSession, managerSession, accountantSession, adminSession}) {
            assertEquals(200, mockMvc.perform(get("/api/chain/advance-payment/" + advanceId).cookie(session))
                    .andReturn().getResponse().getStatus());
        }

        MvcResult confirmed = mockMvc.perform(post("/api/chain/advance-payment/" + advanceId + "/confirm")
                .cookie(adminSession)).andReturn();
        assertEquals(200, confirmed.getResponse().getStatus(), body(confirmed));
    }

    private long createAdvance(Cookie session, String season, String amount) throws Exception {
        MvcResult result = putAdvance(session, advanceBody(season, amount, "RECEIPT-" + UUID.randomUUID()));
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return json(result).path("data").path("id").asLong();
    }

    private MvcResult putAdvance(Cookie session, String requestBody) throws Exception {
        return mockMvc.perform(put("/api/chain/advance-payment").cookie(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody)).andReturn();
    }

    private String advanceBody(String season, String amount, String receiptNumber) {
        return advanceBodyWith(season, amount, receiptNumber, farmer.getId(), collectionPoint.getId(), "NGN");
    }

    private String advanceBodyWith(String season, String amount, String receiptNumber, Long farmerId,
                                   Long collectionPointId, String currency) {
        return """
                {"payingCompany":{"id":%d},"farmer":{"id":%d},"collectionPoint":{"id":%d},
                 "season":"%s","paymentMethod":"CASH","amount":%s,"currency":"%s",
                 "advanceDate":"2026-11-30","receiptNumber":"%s"}
                """.formatted(acme.getId(), farmerId, collectionPointId, season, amount, currency, receiptNumber);
    }

    private String updateBody(long id, String amount, String receiptDocument) {
        String receipt = receiptDocument != null ? ",\"receiptDocument\":" + receiptDocument : "";
        return """
                {"id":%d,"amount":%s,"receiptNumber":"%s"%s}
                """.formatted(id, amount, RECEIPT_MARKER, receipt);
    }

    private String receiptDocumentJson() {
        return """
                {"id":%d,"storageKey":"%s","name":"receipt.txt","contentType":"text/plain","size":12}
                """.formatted(receipt.getId(), receipt.getStorageKey()).replace("\n", " ").trim();
    }

    private void assertRefusedGet(String path, Cookie session) throws Exception {
        MvcResult result = session != null
                ? mockMvc.perform(get(path).cookie(session)).andReturn()
                : mockMvc.perform(get(path)).andReturn();
        int expected = session != null ? 403 : 401;
        assertEquals(expected, result.getResponse().getStatus(), body(result));
        assertFalse(body(result).contains(RECEIPT_MARKER), body(result));
        if (session != null) {
            assertFalse(body(result).contains("Acme farmer"), body(result));
        }
    }

    private long advanceCount() {
        em.flush();
        return em.createQuery("SELECT COUNT(a) FROM AdvancePayment a", Long.class).getSingleResult();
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
