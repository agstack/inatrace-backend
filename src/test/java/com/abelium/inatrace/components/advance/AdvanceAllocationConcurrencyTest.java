package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.company.api.ApiUserCustomer;
import com.abelium.inatrace.components.payment.PaymentService;
import com.abelium.inatrace.components.payment.api.ApiPayment;
import com.abelium.inatrace.components.stockorder.api.ApiStockOrder;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocation;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentMethod;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.db.entities.common.Document;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.payment.PaymentPurposeType;
import com.abelium.inatrace.db.entities.payment.PaymentStatus;
import com.abelium.inatrace.db.entities.payment.PaymentType;
import com.abelium.inatrace.db.entities.payment.RecipientType;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.db.entities.stockorder.enums.PreferredWayOfPayment;
import com.abelium.inatrace.security.service.CustomUserDetails;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.UserCustomerType;
import com.abelium.inatrace.types.UserRole;
import com.abelium.inatrace.types.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class AdvanceAllocationConcurrencyTest extends AbstractMySqlIntegrationTest {

    @Autowired PaymentService paymentService;
    @Autowired EntityManagerFactory entityManagerFactory;

    private Long companyId;
    private Long userId;
    private Long farmerId;
    private Long facilityId;
    private Long documentId;
    private Long stockOrderId;
    private Long advanceId;

    @BeforeEach
    void seed() {
        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            em.getTransaction().begin();

            Company company = new Company();
            company.setName("Concurrent advances " + UUID.randomUUID());
            company.setStatus(CompanyStatus.ACTIVE);
            em.persist(company);

            User user = new User();
            user.setEmail(UUID.randomUUID() + "@concurrent.test");
            user.setName("Concurrent");
            user.setSurname("User");
            user.setPassword("unused");
            user.setRole(UserRole.USER);
            user.setStatus(UserStatus.ACTIVE);
            em.persist(user);

            CompanyUser membership = new CompanyUser();
            membership.setUser(user);
            membership.setCompany(company);
            membership.setRole(CompanyUserRole.COMPANY_USER);
            em.persist(membership);
            company.getUsers().add(membership);

            Facility facility = new Facility();
            facility.setName("Concurrent facility");
            facility.setCompany(company);
            em.persist(facility);

            UserCustomer farmer = new UserCustomer();
            farmer.setName("Concurrent farmer");
            farmer.setCompany(company);
            farmer.setType(UserCustomerType.FARMER);
            em.persist(farmer);

            Document document = new Document();
            document.setStorageKey("concurrent-receipt-" + UUID.randomUUID());
            document.setName("receipt.txt");
            document.setContentType("text/plain");
            document.setSize(12L);
            em.persist(document);

            StockOrder delivery = new StockOrder();
            delivery.setCompany(company);
            delivery.setOrderType(OrderType.PURCHASE_ORDER);
            delivery.setProductionDate(LocalDate.of(2026, 12, 1));
            delivery.setTotalQuantity(new BigDecimal("100.00"));
            delivery.setCost(new BigDecimal("1000.00"));
            delivery.setBalance(new BigDecimal("1000.00"));
            delivery.setCurrency("NGN");
            delivery.setPreferredWayOfPayment(PreferredWayOfPayment.CASH);
            delivery.setProducerUserCustomer(farmer);
            delivery.setCreatedBy(user);
            delivery.setUpdatedBy(user);
            em.persist(delivery);

            AdvancePayment advance = new AdvancePayment();
            advance.setPayingCompany(company);
            advance.setFarmer(farmer);
            advance.setCollectionPoint(facility);
            advance.setSeason("2026/2027");
            advance.setPaymentMethod(AdvancePaymentMethod.CASH);
            advance.setAmount(new BigDecimal("1000.00"));
            advance.setCurrency("NGN");
            advance.setAdvanceDate(LocalDate.of(2026, 11, 1));
            advance.setRecordedAt(Instant.parse("2026-11-01T09:00:00Z"));
            advance.setRecordedBy(user);
            advance.setStatus(AdvancePaymentStatus.CONFIRMED);
            advance.setActiveSeasonKey(company.getId() + ":" + farmer.getId() + ":2026/2027");
            advance.setReceiptDocument(document);
            advance.setReceiptUploadedAt(Instant.parse("2026-11-01T09:00:00Z"));
            advance.setConfirmedAt(Instant.parse("2026-11-02T09:00:00Z"));
            advance.setConfirmedBy(user);
            advance.setConfirmedByCompany(company);
            em.persist(advance);
            em.getTransaction().commit();

            companyId = company.getId();
            userId = user.getId();
            farmerId = farmer.getId();
            facilityId = facility.getId();
            documentId = document.getId();
            stockOrderId = delivery.getId();
            advanceId = advance.getId();
        } finally {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            em.close();
        }
    }

    @AfterEach
    void cleanUp() {
        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            em.getTransaction().begin();
            em.createQuery("DELETE FROM AdvanceAdjustment a WHERE a.advancePayment.id = :advanceId")
                    .setParameter("advanceId", advanceId).executeUpdate();
            em.createQuery("DELETE FROM AdvanceAllocation a WHERE a.advancePayment.id = :advanceId")
                    .setParameter("advanceId", advanceId).executeUpdate();
            em.createQuery("DELETE FROM Payment p WHERE p.stockOrder.id = :stockOrderId")
                    .setParameter("stockOrderId", stockOrderId).executeUpdate();
            em.createQuery("DELETE FROM AdvancePayment a WHERE a.id = :advanceId")
                    .setParameter("advanceId", advanceId).executeUpdate();
            em.createQuery("DELETE FROM StockOrder s WHERE s.id = :stockOrderId")
                    .setParameter("stockOrderId", stockOrderId).executeUpdate();
            em.createQuery("DELETE FROM Facility f WHERE f.id = :facilityId")
                    .setParameter("facilityId", facilityId).executeUpdate();
            em.createQuery("DELETE FROM UserCustomer u WHERE u.id = :farmerId")
                    .setParameter("farmerId", farmerId).executeUpdate();
            em.createQuery("DELETE FROM CompanyUser cu WHERE cu.company.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM Company c WHERE c.id = :companyId")
                    .setParameter("companyId", companyId).executeUpdate();
            em.createQuery("DELETE FROM User u WHERE u.id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            em.createQuery("DELETE FROM Document d WHERE d.id = :documentId")
                    .setParameter("documentId", documentId).executeUpdate();
            em.getTransaction().commit();
        } finally {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            em.close();
        }
    }

    @Test
    void concurrentDeductionsCannotOverspendTheAdvance() throws Exception {
        CustomUserDetails principal = new CustomUserDetails(
                userId, "concurrent@test", "Concurrent", "User", UserRole.USER);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<String> first = paymentTask(principal, ready, start);
            Callable<String> second = paymentTask(principal, ready, start);
            Future<String> firstResult = executor.submit(first);
            Future<String> secondResult = executor.submit(second);

            assertTrue(ready.await(10, TimeUnit.SECONDS), "both deduction tasks must start");
            start.countDown();

            List<String> results = List.of(
                    firstResult.get(30, TimeUnit.SECONDS),
                    secondResult.get(30, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter("OK"::equals).count(), results.toString());

            EntityManager em = entityManagerFactory.createEntityManager();
            try {
                List<AdvanceAllocation> allocations = em.createQuery(
                                "SELECT a FROM AdvanceAllocation a WHERE a.advancePayment.id = :advanceId",
                                AdvanceAllocation.class)
                        .setParameter("advanceId", advanceId)
                        .getResultList();
                assertEquals(1, allocations.size());
                assertEquals(0, new BigDecimal("600.00").compareTo(allocations.get(0).getAmount()));

                BigDecimal allocated = em.createQuery("SELECT COALESCE(SUM(a.amount), 0) FROM AdvanceAllocation a "
                                + "WHERE a.advancePayment.id = :advanceId", BigDecimal.class)
                        .setParameter("advanceId", advanceId)
                        .getSingleResult();
                assertTrue(new BigDecimal("400.00").compareTo(
                        new BigDecimal("1000.00").subtract(allocated)) == 0);
            } finally {
                em.close();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private Callable<String> paymentTask(CustomUserDetails principal, CountDownLatch ready, CountDownLatch start) {
        ApiPayment request = offsetPaymentRequest();
        return () -> {
            ready.countDown();
            start.await();
            try {
                paymentService.createOrUpdatePayment(request, principal, false);
                return "OK";
            } catch (ApiException e) {
                return e.getApiStatus().name();
            }
        };
    }

    private ApiPayment offsetPaymentRequest() {
        ApiPayment request = new ApiPayment();
        ApiStockOrder stockOrder = new ApiStockOrder();
        stockOrder.setId(stockOrderId);
        request.setStockOrder(stockOrder);

        ApiUserCustomer farmer = new ApiUserCustomer();
        farmer.setId(farmerId);
        request.setRecipientType(RecipientType.USER_CUSTOMER);
        request.setRecipientUserCustomer(farmer);
        request.setPaymentType(PaymentType.OFFSETTING);
        request.setPaymentPurposeType(PaymentPurposeType.INVOICE_PAYMENT);
        request.setPaymentStatus(PaymentStatus.UNCONFIRMED);
        request.setAmount(new BigDecimal("600.00"));
        request.setCurrency("NGN");
        request.setAdvancePaymentId(advanceId);
        request.setAdvanceAmount(new BigDecimal("600.00"));
        request.setFormalCreationTime(LocalDate.of(2026, 12, 1));
        return request;
    }
}
