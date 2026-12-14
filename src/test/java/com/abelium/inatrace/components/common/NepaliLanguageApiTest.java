package com.abelium.inatrace.components.common;

import com.abelium.inatrace.db.entities.codebook.FacilityType;
import com.abelium.inatrace.db.entities.codebook.MeasureUnitType;
import com.abelium.inatrace.db.entities.codebook.ProductType;
import com.abelium.inatrace.db.entities.codebook.SemiProduct;
import com.abelium.inatrace.db.entities.common.Country;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.product.Product;
import com.abelium.inatrace.db.entities.product.ProductCompany;
import com.abelium.inatrace.db.entities.value_chain.CompanyValueChain;
import com.abelium.inatrace.db.entities.value_chain.ValueChain;
import com.abelium.inatrace.db.entities.value_chain.enums.ValueChainStatus;
import com.abelium.inatrace.support.AbstractDatabaseIntegrationTest;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.ProductCompanyType;
import com.abelium.inatrace.types.UserRole;
import com.abelium.inatrace.types.UserStatus;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Nepali ({@code NE}) is accepted wherever the API takes a {@code Language}: as a user's or a
 * label's language, and as the language of a translation that is saved and read back.
 *
 * <p>Each write is flushed and the persistence context cleared before the read, so the read goes
 * through the database column rather than the first-level cache.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NepaliLanguageApiTest extends AbstractDatabaseIntegrationTest {

    private static final String NEPALI_NAME = "नेपाली परीक्षण";
    private static final String NEPALI_DESCRIPTION = "नेपाली विवरण";

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager em;
    @Autowired private TokenService tokenService;

    @Value("${INATrace.auth.accessTokenCookieName}")
    private String accessCookieName;

    private Cookie adminSession;
    private Long companyId;
    private Long countryId;
    private Long facilityTypeId;
    private Long measureUnitTypeId;
    private Long semiProductId;
    private Long valueChainId;
    private Long productId;

    @BeforeEach
    void seed() {
        User admin = new User();
        admin.setEmail("nepali-admin-138@test.local");
        admin.setName("Nepali");
        admin.setSurname("Admin");
        admin.setPassword("not-used-in-this-test");
        admin.setRole(UserRole.SYSTEM_ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        em.persist(admin);

        Company company = new Company();
        company.setName("Nepali language company");
        company.setStatus(CompanyStatus.ACTIVE);
        em.persist(company);
        CompanyUser enrollment = new CompanyUser();
        enrollment.setUser(admin);
        enrollment.setCompany(company);
        enrollment.setRole(CompanyUserRole.COMPANY_ADMIN);
        em.persist(enrollment);
        company.getUsers().add(enrollment);
        companyId = company.getId();

        Country country = new Country();
        country.setCode("XN");
        country.setName("Nepali Test Country");
        em.persist(country);
        countryId = country.getId();

        FacilityType facilityType = new FacilityType("NEPALI_138", "Nepali facility type");
        em.persist(facilityType);
        facilityTypeId = facilityType.getId();

        MeasureUnitType measureUnitType = new MeasureUnitType("NEPALI_138", "Nepali unit", BigDecimal.ONE);
        em.persist(measureUnitType);
        measureUnitTypeId = measureUnitType.getId();

        SemiProduct semiProduct = new SemiProduct();
        semiProduct.setName("Nepali semi-product");
        semiProduct.setMeasurementUnitType(measureUnitType);
        em.persist(semiProduct);
        semiProductId = semiProduct.getId();

        ProductType productType = new ProductType();
        productType.setCode("NEPALI_138");
        productType.setName("Nepali product type");
        em.persist(productType);
        ValueChain valueChain = new ValueChain();
        valueChain.setName("Nepali value chain");
        valueChain.setDescription("Nepali value chain");
        valueChain.setValueChainStatus(ValueChainStatus.ENABLED);
        valueChain.setProductType(productType);
        valueChain.setCreatedBy(admin);
        em.persist(valueChain);
        valueChainId = valueChain.getId();
        CompanyValueChain companyValueChain = new CompanyValueChain();
        companyValueChain.setCompany(company);
        companyValueChain.setValueChain(valueChain);
        em.persist(companyValueChain);

        Product product = new Product();
        product.setName("Nepali product");
        product.setDescription("Nepali product");
        product.setCompany(company);
        product.setValueChain(valueChain);
        em.persist(product.getProcess());
        em.persist(product.getResponsibility());
        em.persist(product.getSustainability());
        em.persist(product.getJourney());
        em.persist(product.getSettings());
        em.persist(product.getBusinessToCustomerSettings());
        em.persist(product);
        ProductCompany owner = new ProductCompany();
        owner.setProduct(product);
        owner.setCompany(company);
        owner.setType(ProductCompanyType.OWNER);
        em.persist(owner);
        product.getAssociatedCompanies().add(owner);
        productId = product.getId();

        em.flush();
        adminSession = new Cookie(accessCookieName, tokenService.createAccessToken(admin));
        em.clear();
    }

    @Test
    void userProfileLanguageCanBeNepali() throws Exception {
        perform(put("/api/user/profile"), """
                {"name":"Nepali","surname":"Admin","language":"NE"}""");

        assertEquals("NE", read(get("/api/user/profile"), "$.data.language"));
    }

    @Test
    void productLabelLanguageCanBeNepali() throws Exception {
        Long labelId = id(perform(post("/api/product/label/create"), """
                {"productId":%d,"language":"NE","title":"Nepali label"}""".formatted(productId)));

        assertEquals("NE", read(get("/api/product/label/" + labelId), "$.data.language"));
    }

    @Test
    void companyNepaliTranslationIsSavedAndReadBack() throws Exception {
        perform(put("/api/company/profile"), """
                {"id":%d,"name":"%s","language":"NE"}""".formatted(companyId, NEPALI_NAME));

        assertEquals(NEPALI_NAME, read(get("/api/company/profile/" + companyId).param("language", "NE"), "$.data.name"));
        assertEquals("Nepali language company",
                read(get("/api/company/profile/" + companyId).param("language", "EN"), "$.data.name"),
                "a Nepali update must not overwrite the English name");
    }

    @Test
    void facilityNepaliTranslationIsSavedAndReadBack() throws Exception {
        Long facilityId = id(perform(put("/api/chain/facility"), """
                {"company":{"id":%d},"isCollectionFacility":true,"isPublic":false,
                 "facilityLocation":{"address":{"address":"Nepali facility address","country":{"id":%d}}},
                 "facilityType":{"id":%d},"facilitySemiProductList":[],"facilityFinalProducts":[],
                 "facilityValueChains":[],
                 "translations":[{"language":"EN","name":"Nepali facility"},{"language":"NE","name":"%s"}]}
                """.formatted(companyId, countryId, facilityTypeId, NEPALI_NAME)));

        assertNepaliName(get("/api/chain/facility/" + facilityId), "$.data.name");
    }

    @Test
    void processingActionNepaliTranslationIsSavedAndReadBack() throws Exception {
        Long actionId = id(perform(put("/api/chain/processing-action"), """
                {"company":{"id":%d},"type":"SHIPMENT","finalProductAction":false,
                 "inputSemiProduct":{"id":%d},"valueChains":[{"id":%d}],"prefix":"NEPALI-138",
                 "translations":[{"language":"EN","name":"Nepali action","description":"English"},
                                 {"language":"NE","name":"%s","description":"%s"}],
                 "requiredEvidenceFields":[],"requiredDocumentTypes":[],"supportedFacilities":[]}
                """.formatted(companyId, semiProductId, valueChainId, NEPALI_NAME, NEPALI_DESCRIPTION)));

        assertNepaliName(get("/api/chain/processing-action/" + actionId), "$.data.name");
    }

    @Test
    void codebookNepaliTranslationsAreSavedAndReadBack() throws Exception {
        Long semiProduct = id(perform(put("/api/chain/semi-product"), """
                {"name":"Nepali semi","description":"English","measurementUnitType":{"id":%d},
                 "sku":false,"buyable":true,"skueNdCustomer":false,
                 "translations":[{"language":"EN","name":"Nepali semi","description":"English"},
                                 {"language":"NE","name":"%s","description":"%s"}]}
                """.formatted(measureUnitTypeId, NEPALI_NAME, NEPALI_DESCRIPTION)));
        assertNepaliName(get("/api/chain/semi-product/" + semiProduct), "$.data.name");

        Long evidenceType = id(perform(put("/api/chain/processing-evidence-type"), """
                {"code":"NEPALI_TYPE_138","label":"Nepali evidence","type":"DOCUMENT","fairness":false,
                 "provenance":false,"quality":false,
                 "translations":[{"language":"EN","label":"Nepali evidence"},{"language":"NE","label":"%s"}]}
                """.formatted(NEPALI_NAME)));
        assertNepaliName(get("/api/chain/processing-evidence-type/" + evidenceType), "$.data.label");

        Long evidenceField = id(perform(put("/api/chain/processing-evidence-field"), """
                {"fieldName":"nepali_field_138","label":"Nepali field","type":"STRING",
                 "translations":[{"language":"EN","label":"Nepali field"},{"language":"NE","label":"%s"}]}
                """.formatted(NEPALI_NAME)));
        assertNepaliName(get("/api/chain/processing-evidence-field/" + evidenceField), "$.data.label");

        Long productType = id(perform(post("/api/product-type"), """
                {"code":"NEPALI_PRODUCT_138","name":"Nepali product type","description":"English",
                 "translations":[{"language":"EN","name":"Nepali product type","description":"English"},
                                 {"language":"NE","name":"%s","description":"%s"}]}
                """.formatted(NEPALI_NAME, NEPALI_DESCRIPTION)));
        // ProductTypeController binds the id from a query parameter, not from the path.
        assertNepaliName(get("/api/product-type/" + productType).param("id", productType.toString()), "$.data.name");
    }

    // ------------------------------------------------------------------ helpers

    /** Reads the entity with the {@code language: NE} header and expects the Nepali translation. */
    private void assertNepaliName(MockHttpServletRequestBuilder request, String path) throws Exception {
        assertEquals(NEPALI_NAME, read(request.header("language", "NE"), path));
    }

    private String perform(MockHttpServletRequestBuilder request, String body) throws Exception {
        var response = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body).cookie(adminSession))
                .andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        assertEquals(200, response.getStatus(), response.getContentAsString());
        em.flush();
        em.clear();
        return response.getContentAsString();
    }

    private Object read(MockHttpServletRequestBuilder request, String path) throws Exception {
        var response = mockMvc.perform(request.cookie(adminSession)).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return JsonPath.read(response.getContentAsString(), path);
    }

    private Long id(String body) {
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }
}
