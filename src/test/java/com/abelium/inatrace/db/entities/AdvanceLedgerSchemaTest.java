package com.abelium.inatrace.db.entities;

import com.abelium.inatrace.db.entities.advance.AdvanceAdjustment;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustmentType;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocation;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentMethod;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.facility.Facility;
import com.abelium.inatrace.db.entities.stockorder.StockOrder;
import com.abelium.inatrace.db.entities.stockorder.enums.OrderType;
import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.UserCustomerType;
import com.abelium.inatrace.types.UserRole;
import com.abelium.inatrace.types.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Exercises the advance-ledger mapping against the real database schema.
 *
 * <p>Hibernate owns the table shape in the supported bootstrap, so these tests prove
 * the entity mapping and the database constraints that the service will rely on: a
 * second active advance for the same farmer/season fails, a null active key allows
 * more than one historical advance, and all three entities persist.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdvanceLedgerSchemaTest extends AbstractMySqlIntegrationTest {

    @Autowired EntityManager em;

    private Company company;
    private User user;
    private UserCustomer farmer;
    private Facility collectionPoint;
    private StockOrder delivery;

    @BeforeEach
    void seed() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.test");
        user.setName("Ada");
        user.setSurname("Bookkeeper");
        user.setPassword("unused");
        user.setRole(UserRole.USER);
        user.setStatus(UserStatus.ACTIVE);
        em.persist(user);

        company = new Company();
        company.setName("Cashew " + UUID.randomUUID());
        company.setStatus(CompanyStatus.ACTIVE);
        em.persist(company);

        collectionPoint = new Facility();
        collectionPoint.setName("Collection point");
        collectionPoint.setCompany(company);
        em.persist(collectionPoint);

        farmer = new UserCustomer();
        farmer.setName("Producer");
        farmer.setCompany(company);
        farmer.setType(UserCustomerType.FARMER);
        em.persist(farmer);

        delivery = new StockOrder();
        delivery.setCompany(company);
        delivery.setOrderType(OrderType.PURCHASE_ORDER);
        delivery.setProductionDate(LocalDate.of(2026, 12, 1));
        delivery.setTotalQuantity(new BigDecimal("100.00"));
        delivery.setCreatedBy(user);
        delivery.setUpdatedBy(user);
        em.persist(delivery);
    }

    @Test
    void persistsAdvanceAllocationAndAdjustment() {
        AdvancePayment advance = advance("2026/2027", "NGN-2026-2027-" + UUID.randomUUID());
        em.persist(advance);
        em.flush();

        AdvanceAllocation allocation = new AdvanceAllocation();
        allocation.setAdvancePayment(advance);
        allocation.setStockOrder(delivery);
        allocation.setAmount(new BigDecimal("40.00"));
        allocation.setCurrency("NGN");
        allocation.setRecordedAt(Instant.parse("2026-12-02T10:00:00Z"));
        allocation.setRecordedBy(user);
        em.persist(allocation);

        AdvanceAdjustment adjustment = new AdvanceAdjustment();
        adjustment.setAdvancePayment(advance);
        adjustment.setAllocation(allocation);
        adjustment.setAmount(new BigDecimal("-40.00"));
        adjustment.setType(AdvanceAdjustmentType.ALLOCATION_REVERSAL);
        adjustment.setReason("Delivery corrected");
        adjustment.setRecordedAt(Instant.parse("2026-12-03T10:00:00Z"));
        adjustment.setRecordedBy(user);
        em.persist(adjustment);
        em.flush();
        em.clear();

        AdvancePayment reloaded = em.find(AdvancePayment.class, advance.getId());
        assertNotNull(reloaded);
        assertEquals("2026/2027", reloaded.getSeason());
        assertEquals(AdvancePaymentMethod.CASH, reloaded.getPaymentMethod());
        assertEquals(new BigDecimal("1000.00"), reloaded.getAmount());
        assertNotNull(reloaded.getRecordedAt());
        assertEquals(user.getId(), reloaded.getRecordedBy().getId());
        assertEquals(farmer.getId(), reloaded.getFarmer().getId());
        assertEquals(collectionPoint.getId(), reloaded.getCollectionPoint().getId());

        AdvanceAllocation reloadedAllocation = em.find(AdvanceAllocation.class, allocation.getId());
        assertNotNull(reloadedAllocation);
        assertEquals(advance.getId(), reloadedAllocation.getAdvancePayment().getId());
        assertEquals(delivery.getId(), reloadedAllocation.getStockOrder().getId());
        assertEquals(new BigDecimal("40.00"), reloadedAllocation.getAmount());
        assertEquals("NGN", reloadedAllocation.getCurrency());

        AdvanceAdjustment reloadedAdjustment = em.find(AdvanceAdjustment.class, adjustment.getId());
        assertNotNull(reloadedAdjustment);
        assertEquals(AdvanceAdjustmentType.ALLOCATION_REVERSAL, reloadedAdjustment.getType());
        assertEquals("Delivery corrected", reloadedAdjustment.getReason());
    }

    @Test
    void rejectsSecondActiveAdvanceForSameFarmerAndSeason() {
        String key = company.getId() + ":" + farmer.getId() + ":2026/2027";
        em.persist(advance("2026/2027", key));
        em.flush();

        AdvancePayment duplicate = advance("2026/2027", key);
        assertThrows(PersistenceException.class, () -> {
            em.persist(duplicate);
            em.flush();
        });
    }

    @Test
    void allowsAnotherAdvanceWhenThePreviousOneIsNoLongerActive() {
        em.persist(advance("2026/2027", activeKey("2026/2027")));
        em.persist(advance("2026/2027", null));
        em.persist(advance("2026/2027", null));
        em.flush();
    }

    private AdvancePayment advance(String season, String activeSeasonKey) {
        AdvancePayment advance = new AdvancePayment();
        advance.setPayingCompany(company);
        advance.setFarmer(farmer);
        advance.setCollectionPoint(collectionPoint);
        advance.setSeason(season);
        advance.setPaymentMethod(AdvancePaymentMethod.CASH);
        advance.setAmount(new BigDecimal("1000.00"));
        advance.setCurrency("NGN");
        advance.setAdvanceDate(LocalDate.of(2026, 11, 30));
        advance.setRecordedAt(Instant.parse("2026-12-01T09:00:00Z"));
        advance.setRecordedBy(user);
        advance.setActiveSeasonKey(activeSeasonKey);
        return advance;
    }

    private String activeKey(String season) {
        return company.getId() + ":" + farmer.getId() + ":" + season + ":" + UUID.randomUUID();
    }
}
