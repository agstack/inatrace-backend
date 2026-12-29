package com.abelium.inatrace.components.company;

import com.abelium.inatrace.support.AbstractMySqlIntegrationTest;
import com.abelium.inatrace.support.DeliveryExportSqlObserver;
import com.abelium.inatrace.components.common.TokenService;
import com.abelium.inatrace.components.agstack.AgStackClientService;
import com.abelium.inatrace.components.agstack.AgStackClientTokenManager;
import com.abelium.inatrace.components.agstack.api.ApiRegisterFieldBoundaryResponse;
import com.sun.net.httpserver.HttpServer;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import com.abelium.inatrace.db.entities.codebook.ProductType;
import com.abelium.inatrace.db.entities.common.Address;
import com.abelium.inatrace.db.entities.common.BankInformation;
import com.abelium.inatrace.db.entities.common.Country;
import com.abelium.inatrace.db.entities.common.FarmInformation;
import com.abelium.inatrace.db.entities.common.Plot;
import com.abelium.inatrace.db.entities.common.PlotCoordinate;
import com.abelium.inatrace.db.entities.common.User;
import com.abelium.inatrace.db.entities.common.UserCustomer;
import com.abelium.inatrace.db.entities.common.UserCustomerLocation;
import com.abelium.inatrace.db.entities.common.UserCustomerProductType;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.tools.TranslateTools;
import com.abelium.inatrace.types.CompanyStatus;
import com.abelium.inatrace.types.CompanyUserRole;
import com.abelium.inatrace.types.Gender;
import com.abelium.inatrace.types.Language;
import com.abelium.inatrace.types.UserCustomerType;
import com.abelium.inatrace.types.UserRole;
import com.abelium.inatrace.types.UserStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mapbox.geojson.Feature;
import com.mapbox.geojson.FeatureCollection;
import com.mapbox.turf.TurfMeasurement;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The farmer and plot endpoints of {@link CompanyController}, exercised over the real filter chain.
 *
 * <p>A farmer record is the most sensitive thing this system stores: a named smallholder, their
 * phone number, their bank account, and the satellite coordinates of the land they work. Every one
 * of these endpoints takes an id straight from the URL or the request body, so the only thing
 * standing between one cooperative and another's farmer register is the enrolment check in
 * {@code CompanyService}. These tests hold that line from both sides -- each endpoint is asked once
 * by someone entitled to the data and once by a stranger, and the stranger's response is checked
 * not merely for a 403 but for the absence of the data itself.
 *
 * <p>Two unrelated tenants are seeded: Alice belongs to "Acme Coffee Cooperative", which has one
 * farmer with a bank account and a mapped plot; Bob belongs to "Rival Trading Ltd" and has a farmer
 * of his own. Both authenticate normally -- a real JWT from {@link TokenService} in the access
 * cookie, through the real {@code TokenAuthenticationFilter} -- so a refusal here is the
 * application's authorization decision and not a failure to log in.
 *
 * <p>The markers seeded into Acme's farmer ({@link #BANK_ACCOUNT}, {@link #PLOT_GEO_ID},
 * {@link #PLOT_LATITUDE} and the rest) are deliberately distinctive strings. Asserting a status
 * code alone would not catch an endpoint that answered 403 in the header and still wrote the rows
 * into the body, or an export that streamed a file before the check ran, so every refusal is also
 * searched for those markers.
 *
 * @see com.abelium.inatrace.security.MultiTenantIsolationTest for the same treatment of the
 *      dashboard endpoints
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class FarmerAndPlotApiTest extends AbstractMySqlIntegrationTest {

	/** Markers that must never appear in a response to someone outside Acme. */
	private static final String FARMER_NAME = "Celestine";
	private static final String FARMER_SURNAME = "Uwaseacmeonly";
	private static final String BANK_ACCOUNT = "ACME-IBAN-00000001";
	private static final String INTERNAL_ID = "ACME-F-0001";
	private static final String PLOT_NAME = "Acme North Ridge";
	private static final String PLOT_GEO_ID = "acme-geo-id-9f3a7c";
	private static final String PLOT_LATITUDE = "-1.9438715";
	private static final String PLOT_LONGITUDE = "30.0617283";

	/** Rival's own farmer, used to prove that a listing is scoped and not merely gated. */
	private static final String RIVAL_FARMER_SURNAME = "Mwangirivalonly";

	@Autowired private MockMvc mockMvc;
	@Autowired private EntityManager em;
	@Autowired private TokenService tokenService;
	@Autowired private MessageSource messageSource;
	@MockitoBean private AgStackClientService agStackClientService;
	@Autowired private CompanyService companyService;

	@Value("${INATrace.auth.accessTokenCookieName}")
	private String accessCookieName;

	private Long acmeId;
	private Long rivalId;
	private Long acmeFarmerId;
	private Long acmeSecondFarmerId;
	private Long rivalFarmerId;
	private Long acmePlotId;
	private Long acmeSecondFarmerPlotId;
	private Long coffeeProductTypeId;
	private Long rwandaId;

	private Cookie aliceSession;
	private Cookie bobSession;

	@Test
	void emptyFarmerPageRetainsPaginationEnvelope() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
				.queryParam("limit", "1").queryParam("offset", "100").cookie(aliceSession)).andReturn();
		assertEquals(200, result.getResponse().getStatus(), body(result));
		String expected = new String(getClass().getResourceAsStream("/contract/farmers-empty-page.json").readAllBytes(),
				StandardCharsets.UTF_8);
		org.skyscreamer.jsonassert.JSONAssert.assertEquals(expected, body(result), true);
	}

	@BeforeEach
	void seedTwoTenants() {

		Country rwanda = new Country();
		rwanda.setCode("RW");
		rwanda.setName("Rwanda");
		em.persist(rwanda);

		ProductType coffee = new ProductType();
		coffee.setCode("COFFEE");
		coffee.setName("Coffee");
		em.persist(coffee);

		Company acme = company("Acme Coffee Cooperative");
		Company rival = company("Rival Trading Ltd");

		User alice = user("alice@acme.test", "Alice", "Acme");
		User bob = user("bob@rival.test", "Bob", "Rival");

		enroll(alice, acme);
		enroll(bob, rival);

		// Acme's farmer: the record Bob must never reach, by any route.
		UserCustomer acmeFarmer = farmer(acme, FARMER_NAME, FARMER_SURNAME, rwanda, coffee);
		acmeFarmer.setFarmerCompanyInternalId(INTERNAL_ID);
		acmeFarmer.getBank().setAccountNumber(BANK_ACCOUNT);

		// A mapped plot: four corners and a GeoID, as a farm boundary arrives from the field app.
		Plot acmePlot = plot(acmeFarmer, coffee, PLOT_NAME, PLOT_GEO_ID);

		// A second Acme farmer with a plot of their own. Alice is entitled to both, which is what
		// makes this the right fixture for proving that a plot id is resolved against the farmer in
		// the path and not looked up globally.
		UserCustomer acmeSecondFarmer = farmer(acme, "Jean", "Habimana", rwanda, coffee);
		Plot acmeSecondPlot = plot(acmeSecondFarmer, coffee, "Acme South Slope", "acme-geo-id-2");

		UserCustomer rivalFarmer = farmer(rival, "Grace", RIVAL_FARMER_SURNAME, rwanda, coffee);

		em.flush();

		acmeId = acme.getId();
		rivalId = rival.getId();
		acmeFarmerId = acmeFarmer.getId();
		acmeSecondFarmerId = acmeSecondFarmer.getId();
		rivalFarmerId = rivalFarmer.getId();
		acmePlotId = acmePlot.getId();
		acmeSecondFarmerPlotId = acmeSecondPlot.getId();
		coffeeProductTypeId = coffee.getId();
		rwandaId = rwanda.getId();

		aliceSession = sessionCookie(alice);
		bobSession = sessionCookie(bob);

		// Hand the requests a cold persistence context, so every endpoint loads its entities from
		// the database the way it does in production. It matters: UserCustomer.getAssociations()
		// and its neighbours -- unlike getPlots() and getProductTypes() -- do not initialise
		// themselves when the field is null, so an object still sitting in the session from the
		// seed above would fail in the mapper for a reason no real request ever meets.
		em.flush();
		em.clear();
	}

	// ------------------------------------------------------------------ the farmer register

	@Test
	@DisplayName("A farmer search without searchBy matches the name or the surname instead of answering 500")
	void farmerSearchWithoutSearchByMatchesNameOrSurname() throws Exception {

		for (String query : new String[]{FARMER_NAME.substring(0, 5), FARMER_SURNAME.substring(0, 6)}) {
			MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
							.queryParam("query", query)
							.queryParam("limit", "50")
							.cookie(aliceSession))
					.andReturn();

			assertEquals(200, result.getResponse().getStatus(), body(result));
			assertTrue(body(result).contains(FARMER_SURNAME), "query " + query + ": " + body(result));
			assertFalse(body(result).contains(RIVAL_FARMER_SURNAME), body(result));
		}
	}

	@Test
	@DisplayName("Alice can list her own company's farmers")
	void ownCompanyFarmerListIsReadable() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
						.queryParam("limit", "50")
						.queryParam("offset", "0")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertTrue(result.getResponse().getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE),
				"Farmer lists must retain their JSON response contract");
		assertTrue(body(result).contains("\"status\":\"OK\""), body(result));
		assertTrue(body(result).contains(FARMER_SURNAME),
				"Acme's own farmer should be listed for Acme: " + body(result));
	}

	@Test
	@DisplayName("Bob cannot list the farmers of a company he does not belong to")
	void foreignCompanyFarmerListIsRejected() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
						.queryParam("limit", "50")
						.queryParam("offset", "0")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "the farmer register of another tenant");
		assertDoesNotLeak(result, FARMER_SURNAME, INTERNAL_ID, BANK_ACCOUNT);
	}

	@Test
	@DisplayName("A farmer listing is scoped to the company asked for, not to everything the caller may see")
	void farmerListDoesNotSpillOtherTenantsIn() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
						.queryParam("limit", "50")
						.queryParam("offset", "0")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertFalse(body(result).contains(RIVAL_FARMER_SURNAME),
				"Rival's farmer appeared in Acme's register: " + body(result));
	}

	@Test
	@DisplayName("Alice can read one of her own farmers, bank details included")
	void ownFarmerIsReadable() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertTrue(body(result).contains(BANK_ACCOUNT),
				"the owning company should see its farmer's bank details: " + body(result));
	}

	// ------------------------------------------------------- farmer idempotency

	@Test
	@DisplayName("The same farmer idempotency key returns the first farmer instead of creating a duplicate")
	void sameFarmerIdempotencyKeyReturnsTheSameRecord() throws Exception {

		String key = "farmer-" + UUID.randomUUID();
		String payload = "{\"type\":\"FARMER\",\"name\":\"Idem\",\"surname\":\"Replay\"}";

		MvcResult first = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, first.getResponse().getStatus(), body(first));
		long firstId = new ObjectMapper().readTree(body(first)).get("data").get("id").asLong();

		MvcResult retry = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, retry.getResponse().getStatus(), body(retry));
		long retryId = new ObjectMapper().readTree(body(retry)).get("data").get("id").asLong();

		assertEquals(firstId, retryId, "a retry must return the farmer created by the first request");
		assertEquals(1L, farmersWithClientRequestId(key), "the retry must not insert a second farmer");
	}

	@Test
	@DisplayName("Different farmer idempotency keys create different farmers")
	void differentFarmerIdempotencyKeysCreateDifferentRecords() throws Exception {

		String firstKey = "farmer-" + UUID.randomUUID();
		String secondKey = "farmer-" + UUID.randomUUID();
		String payload = "{\"type\":\"FARMER\",\"name\":\"Idem\",\"surname\":\"Distinct\"}";

		MvcResult first = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", firstKey)
						.cookie(aliceSession))
				.andReturn();
		MvcResult second = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", secondKey)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, first.getResponse().getStatus(), body(first));
		assertEquals(200, second.getResponse().getStatus(), body(second));
		long firstId = new ObjectMapper().readTree(body(first)).get("data").get("id").asLong();
		long secondId = new ObjectMapper().readTree(body(second)).get("data").get("id").asLong();

		assertTrue(firstId != secondId, "different keys describe different farmers");
		assertEquals(1L, farmersWithClientRequestId(firstKey));
		assertEquals(1L, farmersWithClientRequestId(secondKey));
	}

	@Test
	@DisplayName("A farmer idempotency key is scoped to the company, not shared across tenants")
	void farmerIdempotencyKeyIsScopedToTheCompany() throws Exception {

		String key = "farmer-" + UUID.randomUUID();
		String payload = "{\"type\":\"FARMER\",\"name\":\"Idem\",\"surname\":\"Tenant\"}";

		MvcResult acme = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();
		MvcResult rival = mockMvc.perform(post("/api/company/userCustomers/add/" + rivalId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.header("Idempotency-Key", key)
						.cookie(bobSession))
				.andReturn();

		assertEquals(200, acme.getResponse().getStatus(), body(acme));
		assertEquals(200, rival.getResponse().getStatus(), body(rival));
		long acmeFarmerId = new ObjectMapper().readTree(body(acme)).get("data").get("id").asLong();
		long rivalFarmerId = new ObjectMapper().readTree(body(rival)).get("data").get("id").asLong();

		assertTrue(acmeFarmerId != rivalFarmerId, "the same key in another company is a different farmer");
		assertEquals(2L, farmersWithClientRequestId(key));
	}

	@Test
	@DisplayName("An oversized farmer idempotency key is rejected before creating anything")
	void oversizedFarmerIdempotencyKeyIsRejected() throws Exception {

		String key = "x".repeat(65);

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"type\":\"FARMER\",\"name\":\"Idem\",\"surname\":\"TooLong\"}")
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		assertTrue(body(result).contains("INVALID_REQUEST"), body(result));
		assertEquals(0L, farmersWithClientRequestId(key), "a rejected key must not create a farmer");
	}

	// --------------------------------------------------------- plot idempotency

	@Test
	@DisplayName("The same plot idempotency key returns the first plot instead of creating a duplicate")
	void samePlotIdempotencyKeyReturnsTheSameRecord() throws Exception {

		String key = "plot-" + UUID.randomUUID();
		long before = plotCount(acmeFarmerId);

		MvcResult first = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(newPlotJson("Idempotent plot"))
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, first.getResponse().getStatus(), body(first));
		long firstId = new ObjectMapper().readTree(body(first)).get("data").get("id").asLong();

		MvcResult retry = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(newPlotJson("Idempotent plot"))
						.header("Idempotency-Key", key)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, retry.getResponse().getStatus(), body(retry));
		long retryId = new ObjectMapper().readTree(body(retry)).get("data").get("id").asLong();

		assertEquals(firstId, retryId, "a retry must return the plot created by the first request");
		assertEquals(before + 1, plotCount(acmeFarmerId), "the retry must not insert a second plot");
		assertEquals(1L, plotsWithClientRequestId(key));
	}

	@Test
	@DisplayName("Bob cannot read a farmer of another tenant by guessing the id")
	void foreignFarmerByIdIsRejected() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId)
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "a farmer record belonging to another tenant");
		assertDoesNotLeak(result, FARMER_SURNAME, BANK_ACCOUNT, INTERNAL_ID, PLOT_GEO_ID);
	}

	// ------------------------------------------------------------------ plots

	@Test
	@DisplayName("Alice can read the plots of her own company")
	void ownCompanyPlotsAreReadable() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/plots")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertTrue(result.getResponse().getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE),
				"Plot lists must retain their JSON response contract");
		assertTrue(body(result).contains("\"status\":\"OK\""), body(result));
		assertTrue(body(result).contains("\"plotName\":\"" + PLOT_NAME + "\""), body(result));
		assertTrue(body(result).contains("\"geoId\":\"" + PLOT_GEO_ID + "\""), body(result));
		assertTrue(body(result).contains("\"coordinates\":"), body(result));
		assertTrue(body(result).contains(PLOT_NAME), body(result));
		assertTrue(body(result).contains(PLOT_GEO_ID), body(result));
	}

	@Test
	@DisplayName("Bob cannot read the plots of a company he does not belong to")
	void foreignCompanyPlotsAreRejected() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/plots")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "the mapped plots of another tenant");
		assertDoesNotLeak(result, PLOT_NAME, PLOT_GEO_ID, PLOT_LATITUDE, PLOT_LONGITUDE);
	}

	@Test
	@DisplayName("Alice can add a plot to her own farmer")
	void plotCanBeAddedToOwnFarmer() throws Exception {

		long before = plotCount(acmeFarmerId);

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(newPlotJson("Acme East Terrace"))
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before + 1, plotCount(acmeFarmerId),
				"the plot should have been recorded against the farmer");
	}

	// ------------------------------------------------- coordinate validation

	@Test
	@DisplayName("A plot with an out-of-range latitude is rejected without creating anything")
	void createPlotRejectsOutOfRangeCoordinates() throws Exception {

		long before = plotCount(acmeFarmerId);
		String payload = newPlotJson("Out of range")
				.replace("\"latitude\":-1.9500000", "\"latitude\":200.0");

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		assertEquals(before, plotCount(acmeFarmerId), "a rejected plot must not be stored");
	}

	@Test
	@DisplayName("A new farmer with an out-of-range plot coordinate is rejected without creating the farmer")
	void createFarmerRejectsOutOfRangePlotCoordinates() throws Exception {

		long before = farmersWithSurname("Badplot");
		String payload = "{\"type\":\"FARMER\",\"name\":\"Bad\",\"surname\":\"Badplot\","
				+ "\"plots\":[{\"plotName\":\"Bad boundary\",\"crop\":{\"id\":" + coffeeProductTypeId + "},"
				+ "\"coordinates\":[{\"latitude\":200.0,\"longitude\":30.07}]}]}";

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		assertEquals(before, farmersWithSurname("Badplot"), "a rejected farmer must not be stored");
	}

	@Test
	@DisplayName("An edit with an out-of-range plot coordinate is rejected and leaves the farmer unchanged")
	void updateFarmerRejectsOutOfRangePlotCoordinates() throws Exception {

		MvcResult current = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, current.getResponse().getStatus(), body(current));
		ObjectNode farmer = (ObjectNode) new ObjectMapper().readTree(body(current)).get("data");
		farmer.put("name", "Renamed by invalid edit");
		ObjectNode coordinate = (ObjectNode) farmer.get("plots").get(0).get("coordinates").get(0);
		coordinate.put("latitude", 200.0);

		MvcResult result = mockMvc.perform(put("/api/company/userCustomers/edit")
						.contentType(MediaType.APPLICATION_JSON)
						.content(farmer.toString())
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		em.flush();
		em.clear();
		UserCustomer stored = em.find(UserCustomer.class, acmeFarmerId);
		assertEquals(FARMER_NAME, stored.getName(), "a rejected edit must not rename the farmer");
		assertTrue(stored.getPlots().stream().flatMap(plot -> plot.getCoordinates().stream())
						.noneMatch(c -> c.getLatitude() != null && c.getLatitude() > 90),
				"a rejected edit must not store an out-of-range latitude");
	}

	@Test
	@DisplayName("A plot coordinate without latitude is rejected")
	void createPlotRejectsMissingCoordinate() throws Exception {

		long before = plotCount(acmeFarmerId);
		String payload = newPlotJson("Missing latitude")
				.replace("\"latitude\":-1.9500000", "\"latitude\":null");

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		assertEquals(before, plotCount(acmeFarmerId), "a rejected plot must not be stored");
	}

	@Test
	@DisplayName("Zero and the valid coordinate limits are accepted")
	void createPlotAcceptsZeroAndCoordinateLimits() throws Exception {

		long before = plotCount(acmeFarmerId);
		String payload = "{\"plotName\":\"Coordinate limits\",\"crop\":{\"id\":" + coffeeProductTypeId + "},"
				+ "\"coordinates\":[{\"latitude\":0.0,\"longitude\":0.0},"
				+ "{\"latitude\":90.0,\"longitude\":180.0}]}";

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before + 1, plotCount(acmeFarmerId),
				"a plot within the coordinate limits must be stored");
	}

	@Test
	@DisplayName("Bob cannot add a plot to a farmer of another tenant")
	void plotCannotBeAddedToForeignFarmer() throws Exception {

		long before = plotCount(acmeFarmerId);

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
						.contentType(MediaType.APPLICATION_JSON)
						.content(newPlotJson("Bob's Intrusion"))
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "writing a plot onto another tenant's farmer");
		assertEquals(before, plotCount(acmeFarmerId),
				"a refused request must not have written a plot anyway");
	}

	@Test
	@DisplayName("Bob cannot refresh the GeoID of a plot belonging to another tenant")
	void geoIdRefreshOnForeignPlotIsRejected() throws Exception {

		MvcResult result = mockMvc.perform(
						post("/api/company/userCustomers/" + acmeFarmerId + "/plots/" + acmePlotId + "/updateGeoID")
								.cookie(bobSession))
				.andReturn();

		assertRefused(result, "refreshing the GeoID of another tenant's plot");
		assertDoesNotLeak(result, PLOT_NAME, PLOT_GEO_ID);

		em.flush();
		em.clear();
		assertEquals(PLOT_GEO_ID, em.find(Plot.class, acmePlotId).getGeoId(),
				"a refused refresh must not change the stored GeoID");
	}

	@Test
	@DisplayName("A plot keeps its GeoID while its boundary is the same, and gets a new one when it changes")
	void geoIdFollowsThePlotBoundary() throws Exception {
		ApiRegisterFieldBoundaryResponse registered = new ApiRegisterFieldBoundaryResponse();
		registered.setGeoID("geo-of-the-new-boundary");
		when(agStackClientService.registerFieldBoundaryResponse(anyList())).thenReturn(registered);

		// The stored corners, sent without ids and with the ring closed: the boundary is the same.
		String same = "-1.943872,30.061728;-1.942872,30.061728;-1.942872,30.062728;-1.943872,30.062728;-1.943872,30.061728";
		assertEquals(PLOT_GEO_ID, geoIdAfterEditingBoundary(same));
		verify(agStackClientService, never()).registerFieldBoundaryResponse(anyList());

		// One corner moved: the stored GeoID names a different piece of land.
		String moved = same.replace("-1.942872,30.062728", "-1.941872,30.063728");
		assertEquals("geo-of-the-new-boundary", geoIdAfterEditingBoundary(moved));

		// Without the registry the plot is left without a GeoID, and the next save asks again.
		doThrow(new RuntimeException("registry down")).when(agStackClientService).registerFieldBoundaryResponse(anyList());
		assertNull(geoIdAfterEditingBoundary(same));
		doReturn(registered).when(agStackClientService).registerFieldBoundaryResponse(anyList());
		assertEquals("geo-of-the-new-boundary", geoIdAfterEditingBoundary(same));
	}

	/**
	 * Edits Acme's farmer the way the UIs do, sending the record as returned with other corners for its
	 * plot ("lat,lng;..."), and returns the GeoID the plot is left with.
	 */
	private String geoIdAfterEditingBoundary(String corners) throws Exception {
		MvcResult read = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId).cookie(aliceSession)).andReturn();
		assertEquals(200, read.getResponse().getStatus(), body(read));
		ObjectNode farmer = (ObjectNode) new ObjectMapper().readTree(body(read)).path("data");
		ArrayNode coordinates = ((ObjectNode) farmer.withArray("plots").get(0)).putArray("coordinates");
		for (String corner : corners.split(";")) {
			String[] latLng = corner.split(",");
			coordinates.addObject()
					.put("latitude", Double.parseDouble(latLng[0]))
					.put("longitude", Double.parseDouble(latLng[1]));
		}

		MvcResult edited = mockMvc.perform(put("/api/company/userCustomers/edit")
						.contentType(MediaType.APPLICATION_JSON)
						.content(farmer.toString())
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, edited.getResponse().getStatus(), body(edited));

		em.flush();
		em.clear();
		return em.find(Plot.class, acmePlotId).getGeoId();
	}

	@Test
	void geoIdRefreshRecoversAfterProviderFailureAndRejectsForeignTenant() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		AtomicInteger loginCalls = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/login", exchange -> {
			loginCalls.incrementAndGet();
			byte[] body = ("{\"access_token\":\"test-token-" + loginCalls.get() + "\"}")
					.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (var output = exchange.getResponseBody()) { output.write(body); }
		});
		server.createContext("/register-field-boundary", exchange -> {
			boolean fail = calls.incrementAndGet() == 1;
			byte[] body = (fail ? "{\"error\":\"synthetic-error\"}" : "{\"Geo Id\":\"recovered-geo\"}")
					.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(fail ? 401 : 200, body.length);
			try (var output = exchange.getResponseBody()) { output.write(body); }
		});
		server.start();
		String url = "http://127.0.0.1:" + server.getAddress().getPort();
		AgStackClientTokenManager tokens = new AgStackClientTokenManager();
		ReflectionTestUtils.setField(tokens, "baseURL", url);
		ReflectionTestUtils.setField(tokens, "email", "synthetic@example.test");
		ReflectionTestUtils.setField(tokens, "password", "synthetic-password");
		AgStackClientService client = new AgStackClientService(tokens);
		ReflectionTestUtils.setField(client, "baseURL", url);
		Object previousClient = ReflectionTestUtils.getField(companyService, "agStackClientService");
		Logger logger = (Logger) LoggerFactory.getLogger(CompanyService.class);
		ListAppender<ILoggingEvent> logs = new ListAppender<>();
		logs.start();
		logger.addAppender(logs);
		try {
			ReflectionTestUtils.setField(companyService, "agStackClientService", client);
			Plot plot = em.find(Plot.class, acmePlotId);
			plot.setGeoId(null);
			em.flush();
			em.clear();
			String path = "/api/company/userCustomers/" + acmeFarmerId + "/plots/" + acmePlotId + "/updateGeoID";
			assertRefused(mockMvc.perform(post(path).cookie(bobSession)).andReturn(), "foreign plot");
			assertEquals(0, calls.get());
			assertEquals(0, loginCalls.get());
			MvcResult failedRefresh = mockMvc.perform(post(path).cookie(aliceSession)).andReturn();
			assertEquals(200, failedRefresh.getResponse().getStatus());
			assertFalse(body(failedRefresh).contains("synthetic-error"));
			for (String marker : List.of("synthetic-error", "synthetic@example.test", "synthetic-password", "test-token-1")) {
				assertFalse(body(failedRefresh).contains(marker));
				assertTrue(logs.list.stream().noneMatch(event -> event.getFormattedMessage().contains(marker)));
			}
			em.flush();
			em.clear();
			assertNull(em.find(Plot.class, acmePlotId).getGeoId());
			assertEquals(200, mockMvc.perform(post(path).cookie(aliceSession)).andReturn().getResponse().getStatus());
			em.flush();
			em.clear();
			assertEquals("recovered-geo", em.find(Plot.class, acmePlotId).getGeoId());
			assertEquals(2, calls.get());
			assertEquals(2, loginCalls.get(), "401 must cause a new login on the next request");

			calls.set(0);
			long before = plotCount(acmeFarmerId);
			String createPath = "/api/company/userCustomers/" + acmeFarmerId + "/plots/add";
			MvcResult failedCreate = mockMvc.perform(post(createPath).cookie(aliceSession)
					.contentType(MediaType.APPLICATION_JSON).content(newPolygonPlotJson("Failed boundary"))).andReturn();
			assertEquals(200, failedCreate.getResponse().getStatus());
			em.flush();
			em.clear();
			assertEquals(before + 1, plotCount(acmeFarmerId));
			assertNull(importedPlot("Failed boundary").getGeoId());
			MvcResult successfulCreate = mockMvc.perform(post(createPath).cookie(aliceSession)
					.contentType(MediaType.APPLICATION_JSON).content(newPolygonPlotJson("Successful boundary"))).andReturn();
			assertEquals(200, successfulCreate.getResponse().getStatus());
			em.flush();
			em.clear();
			assertEquals(before + 2, plotCount(acmeFarmerId));
			assertEquals("recovered-geo", importedPlot("Successful boundary").getGeoId());
			assertEquals(2, calls.get());
		} finally {
			logger.detachAppender(logs);
			logs.stop();
			ReflectionTestUtils.setField(companyService, "agStackClientService", previousClient);
			server.stop(0);
		}
	}

	@Test
	@DisplayName("A plot id is resolved against the farmer in the path, not looked up globally")
	void geoIdRefreshRejectsAPlotOfADifferentFarmer() throws Exception {

		// Alice is entitled to both farmers, so nothing here is an enrolment failure: the question
		// is only whether the service takes the plot id at face value. It must not -- a plot is
		// addressed through its farmer, and a mismatched pair is an invalid request.
		MvcResult result = mockMvc.perform(
						post("/api/company/userCustomers/" + acmeFarmerId
								+ "/plots/" + acmeSecondFarmerPlotId + "/updateGeoID")
								.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(),
				"a plot belonging to a different farmer should be an invalid request, not an update. Got "
						+ result.getResponse().getStatus() + ": " + body(result));
	}

	// ------------------------------------------------------------------ geo data in and out

	@Test
	@DisplayName("Alice can export the geo data of her own farmer")
	void ownFarmerGeoDataIsExportable() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId + "/exportGeoData")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));

		String geoJson = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		assertTrue(geoJson.contains(PLOT_GEO_ID), "the export should carry the plot's GeoID: " + geoJson);
		assertTrue(geoJson.contains("Polygon"), "four corners should export as a polygon: " + geoJson);
	}

	@Test
	@DisplayName("Bob cannot export the geo data of another tenant's farmer")
	void foreignFarmerGeoDataExportIsRejected() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId + "/exportGeoData")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "the geo data of another tenant's farmer");

		// This endpoint streams bytes rather than JSON, so the file itself is what gets searched.
		String file = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		for (String marker : List.of(PLOT_GEO_ID, PLOT_LATITUDE, PLOT_LONGITUDE)) {
			assertFalse(file.contains(marker),
					"the plot boundary of another tenant was downloaded (found " + marker + "): " + file);
		}
	}

	@Test
	@DisplayName("Bob cannot upload geo data onto another tenant's farmer")
	void foreignFarmerGeoDataUploadIsRejected() throws Exception {

		long before = plotCount(acmeFarmerId);

		MockMultipartFile upload = new MockMultipartFile(
				"file", "boundary.geojson", "application/geo+json",
				("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},"
						+ "\"geometry\":{\"type\":\"Point\",\"coordinates\":[30.1,-1.9]}}]}")
						.getBytes(StandardCharsets.UTF_8));

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
						.file(upload)
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "uploading a boundary onto another tenant's farmer");
		assertEquals(before, plotCount(acmeFarmerId),
				"a refused upload must not have created a plot");
		org.mockito.Mockito.verifyNoInteractions(agStackClientService);
	}

	@Test
	@DisplayName("Geo-data upload for a farmer without a product type is rejected")
	void geoDataUploadWithoutProductTypeIsRejected() throws Exception {

		Long farmerId = farmerWithoutProductType();
		long before = plotCount(farmerId);
		String geoJson = "{\"type\":\"FeatureCollection\",\"features\":["
				+ "{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Point\",\"coordinates\":[30.1,-1.9]}},"
				+ "{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":["
				+ "[[30.0600,-1.9400],[30.0610,-1.9400],[30.0610,-1.9410],[30.0600,-1.9410],[30.0600,-1.9400]]]}}]}";

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + farmerId + "/uploadGeoData")
						.file(new MockMultipartFile("file", "no-product-type.geojson", "application/geo+json",
								geoJson.getBytes(StandardCharsets.UTF_8)))
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(), body(result));
		assertTrue(body(result).contains("product type"), body(result));
		assertEquals(before, plotCount(farmerId),
				"a rejected upload must not create a plot");
	}

	@Test
	@DisplayName("Unsupported geo-data without a product type remains a no-op")
	void unsupportedGeoDataWithoutProductTypeRemainsNoOp() throws Exception {

		Long farmerId = farmerWithoutProductType();
		long before = plotCount(farmerId);
		String geoJson = "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},"
				+ "\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[30.0600,-1.9400],[30.0610,-1.9410]]}}]}";

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + farmerId + "/uploadGeoData")
						.file(new MockMultipartFile("file", "line.geojson", "application/geo+json",
								geoJson.getBytes(StandardCharsets.UTF_8)))
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before, plotCount(farmerId),
				"unsupported geometry must remain a no-op");
	}

	@Test
	@DisplayName("GeoJSON polygon areas are converted from square metres to truncated hectares")
	void geoDataUploadConvertsPolygonAreaToHectares() throws Exception {

		long before = plotCount(acmeFarmerId);
		String geoJson = "{\"type\":\"FeatureCollection\",\"features\":["
				+ "{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":["
				+ "[[30.0600,-1.9400],[30.0610,-1.9400],[30.0610,-1.9410],[30.0600,-1.9410],[30.0600,-1.9400]]]}}"
				+ ",{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"Point\",\"coordinates\":[30.0620,-1.9420]}}]}";

		Feature polygon = FeatureCollection.fromJson(geoJson).features().get(0);
		double expectedHectares = Math.floor((TurfMeasurement.area(polygon) / 10_000d) * 100) / 100;

		MockMultipartFile upload = new MockMultipartFile(
				"file", "boundary.geojson", "application/geo+json", geoJson.getBytes(StandardCharsets.UTF_8));

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
						.file(upload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before + 2, plotCount(acmeFarmerId),
				"the polygon and point from the GeoJSON upload should both be recorded");

		em.flush();
		em.clear();

		Plot polygonPlot = importedPlot("Plot 1");
		assertEquals("ha", polygonPlot.getUnit());
		assertEquals(expectedHectares, polygonPlot.getSize(), 0.000001,
				"a GeoJSON area in square metres must be converted to hectares before persistence");
		assertEquals(5, polygonPlot.getCoordinates().size(),
				"the closed polygon ring should be preserved");
		assertEquals(coffeeProductTypeId, polygonPlot.getCrop().getId());

		Plot pointPlot = importedPlot("Point 1");
		assertEquals(1, pointPlot.getCoordinates().size(),
				"point uploads must remain point plots and must not receive an area calculation");
		assertEquals(30.0620, pointPlot.getCoordinates().get(0).getLongitude(), 0.000001);
		assertEquals(-1.9420, pointPlot.getCoordinates().get(0).getLatitude(), 0.000001);
		assertNull(pointPlot.getSize(), "point uploads must not receive a polygon area");
		assertNull(pointPlot.getUnit(), "point uploads must not be labelled as hectares");
	}

	@Test
	@DisplayName("independent rectangle areas match imported plots and exported geometry")
	void rectangleAreasAndCoordinatesSurviveImportAndExport() throws Exception {
		org.mockito.Mockito.when(agStackClientService.registerFieldBoundaryResponse(org.mockito.ArgumentMatchers.anyList()))
				.thenReturn(new com.abelium.inatrace.components.agstack.api.ApiRegisterFieldBoundaryResponse());
		StringBuilder features = new StringBuilder();
		int count = 8;
		for (int i = 0; i < count; i++) {
			double west = 30.0 + i * 0.01;
			double south = -1.94;
			double east = west + (i + 1) * 0.0002;
			double north = south + 0.001;
			if (i > 0) features.append(',');
			features.append(Feature.fromGeometry(com.mapbox.geojson.Polygon.fromLngLats(List.of(
					PlotGeometryPropertiesTest.rectangle(west, south, east, north)))).toJson());
		}
		String geoJson = "{\"type\":\"FeatureCollection\",\"features\":[" + features + "]}";
		long before = plotCount(acmeFarmerId);
		MockMultipartFile upload = new MockMultipartFile("file", "rectangles.geojson", "application/geo+json",
				geoJson.getBytes(StandardCharsets.UTF_8));
		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
				.file(upload).cookie(aliceSession)).andReturn();
		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before + count, plotCount(acmeFarmerId));
		org.mockito.Mockito.verify(agStackClientService, org.mockito.Mockito.times(count))
				.registerFieldBoundaryResponse(org.mockito.ArgumentMatchers.anyList());
		em.flush();
		em.clear();
		for (int i = 0; i < count; i++) {
			double west = 30.0 + i * 0.01;
			double expected = Math.floor(PlotGeometryPropertiesTest.rectangleArea(west, -1.94,
					west + (i + 1) * 0.0002, -1.939) / 100) / 100;
			Plot plot = importedPlot("Plot " + (i + 1));
			assertEquals(expected, plot.getSize(), 0.000001);
			if (i == 0) {
				double wrongDivisor = Math.floor(PlotGeometryPropertiesTest.rectangleArea(west, -1.94,
						west + 0.0002, -1.939) / 10) / 100;
				assertTrue(Math.abs(plot.getSize() - wrongDivisor) > 0.000001,
						"persisted area must distinguish the historical tenfold divisor");
			}
			assertEquals("ha", plot.getUnit());
			assertEquals(coffeeProductTypeId, plot.getCrop().getId());
			assertEquals(5, plot.getCoordinates().size());
			assertTrue(plot.getCoordinates().stream().anyMatch(p -> Math.abs(p.getLongitude() - west) < 0.000001
					&& Math.abs(p.getLatitude() + 1.94) < 0.000001));
		}
		MvcResult exported = mockMvc.perform(get("/api/company/userCustomers/" + acmeFarmerId + "/exportGeoData")
				.cookie(aliceSession)).andReturn();
		assertEquals(200, exported.getResponse().getStatus());
		var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(exported.getResponse().getContentAsByteArray());
		assertEquals(before + count, json.path("features").size());
		assertEquals("FeatureCollection", json.path("type").asText());
		for (int i = 0; i < count; i++) {
			double west = 30.0 + i * 0.01;
			double east = west + (i + 1) * 0.0002;
			boolean found = false;
			for (var feature : json.path("features")) {
				if (!"Polygon".equals(feature.path("geometry").path("type").asText())) continue;
				var ring = feature.path("geometry").path("coordinates").path(0);
				if (ring.size() < 5) continue;
				java.util.Set<String> actualVertices = new java.util.HashSet<>();
				java.util.List<String> actualRing = new java.util.ArrayList<>();
				for (var point : ring) {
					String coordinate = String.format(java.util.Locale.ROOT, "%.6f,%.6f",
							point.path(0).asDouble(), point.path(1).asDouble());
					actualVertices.add(coordinate);
					actualRing.add(coordinate);
				}
				java.util.Set<String> expectedVertices = new java.util.HashSet<>();
				for (var point : PlotGeometryPropertiesTest.rectangle(west, -1.94, east, -1.939)) {
					expectedVertices.add(String.format(java.util.Locale.ROOT, "%.6f,%.6f", point.longitude(), point.latitude()));
				}
				if (expectedVertices.equals(actualVertices) && ring.get(0).equals(ring.get(ring.size() - 1))) {
					while (actualRing.size() > 1 && actualRing.get(actualRing.size() - 1).equals(actualRing.get(0))) {
						actualRing.remove(actualRing.size() - 1);
					}
					List<String> expectedRing = new ArrayList<>();
					for (var point : PlotGeometryPropertiesTest.rectangle(west, -1.94, east, -1.939).subList(0, 4)) {
						expectedRing.add(String.format(java.util.Locale.ROOT, "%.6f,%.6f", point.longitude(), point.latitude()));
					}
					boolean sameRing = false;
					for (int direction : new int[]{1, -1}) {
						for (int start = 0; start < 4; start++) {
							List<String> candidate = new ArrayList<>();
							for (int vertex = 0; vertex < 4; vertex++) {
								candidate.add(expectedRing.get(Math.floorMod(start + direction * vertex, 4)));
							}
							sameRing |= candidate.equals(actualRing);
						}
					}
					assertTrue(sameRing, "exported vertices must form the original boundary");
					assertTrue(feature.path("properties").has("geoID"));
					found = true;
					break;
				}
			}
			assertTrue(found, "missing exported rectangle " + i);
		}
	}

	@Test
	@DisplayName("small polygons truncate on either side of one hundred square metres")
	void smallPolygonAreasRespectHectareThreshold() throws Exception {
		org.mockito.Mockito.when(agStackClientService.registerFieldBoundaryResponse(org.mockito.ArgumentMatchers.anyList()))
				.thenReturn(new com.abelium.inatrace.components.agstack.api.ApiRegisterFieldBoundaryResponse());
		List<Feature> features = new ArrayList<>();
		for (double north : new double[]{0.0008, 0.0010}) {
			features.add(Feature.fromGeometry(com.mapbox.geojson.Polygon.fromLngLats(List.of(
					PlotGeometryPropertiesTest.rectangle(30.0, 0.0, 30.00001, north)))));
		}
		String json = FeatureCollection.fromFeatures(features).toJson();
		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
				.file(new MockMultipartFile("file", "small.geojson", "application/geo+json", json.getBytes(StandardCharsets.UTF_8)))
				.cookie(aliceSession)).andReturn();
		assertEquals(200, result.getResponse().getStatus(), body(result));
		em.flush();
		em.clear();
		assertEquals(0.00, importedPlot("Plot 1").getSize(), 0.000001);
		assertEquals(0.01, importedPlot("Plot 2").getSize(), 0.000001);
		assertTrue(PlotGeometryPropertiesTest.rectangleArea(30.0, 0, 30.00001, 0.0008) < 100);
		assertTrue(PlotGeometryPropertiesTest.rectangleArea(30.0, 0, 30.00001, 0.0010) > 100);
	}

	@Test
	@DisplayName("Malformed GeoJSON is rejected without creating a partial plot import")
	void malformedGeoDataIsRejectedWithoutCreatingPlots() throws Exception {

		long before = plotCount(acmeFarmerId);
		MockMultipartFile upload = new MockMultipartFile(
				"file", "broken.geojson", "application/geo+json",
				"{ definitely-not-geojson".getBytes(StandardCharsets.UTF_8));

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
						.file(upload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, result.getResponse().getStatus(),
				"malformed GeoJSON must be rejected as an invalid request: " + body(result));
		assertEquals(before, plotCount(acmeFarmerId),
				"a rejected GeoJSON file must not create any plots");
	}

	@Test
	@DisplayName("Malformed GeoJSON does not disclose the uploaded filename or payload in logs")
	void malformedGeoDataDoesNotDiscloseUploadedContentInLogs() throws Exception {
		ch.qos.logback.classic.Logger root = (ch.qos.logback.classic.Logger)
				org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
				new ch.qos.logback.core.read.ListAppender<>();
		appender.start();
		root.addAppender(appender);
		try {
			MockMultipartFile upload = new MockMultipartFile("file", "private-filename-marker.geojson",
					"application/geo+json", "{ coordinates: private-coordinate-marker"
					.getBytes(StandardCharsets.UTF_8));
			MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
					.file(upload).cookie(aliceSession)).andReturn();
			assertEquals(400, result.getResponse().getStatus());
			for (ch.qos.logback.classic.spi.ILoggingEvent event : appender.list) {
				assertFalse(event.getFormattedMessage().contains("private-filename-marker"));
				assertFalse(event.getFormattedMessage().contains("private-coordinate-marker"));
				if (event.getThrowableProxy() != null) {
					String throwable = ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(event.getThrowableProxy());
					assertFalse(throwable.contains("private-filename-marker"));
					assertFalse(throwable.contains("private-coordinate-marker"));
				}
			}
		} finally {
			root.detachAppender(appender);
			appender.stop();
		}
	}

	@Test
	@DisplayName("Unsupported GeoJSON geometries are ignored without creating plots")
	void unsupportedGeoDataGeometryDoesNotCreatePlots() throws Exception {

		long before = plotCount(acmeFarmerId);
		MockMultipartFile upload = new MockMultipartFile(
				"file", "line.geojson", "application/geo+json",
				("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},"
						+ "\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[30.0600,-1.9400],[30.0610,-1.9410]]}}]}")
						.getBytes(StandardCharsets.UTF_8));

		MvcResult result = mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
						.file(upload)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertEquals(before, plotCount(acmeFarmerId),
				"the importer currently creates plots only for Polygon and Point features");
	}

	// ------------------------------------------------------------------ the bulk export
	@Test
	void farmerExportBatchesQueriesAndPreservesEachPlot() throws Exception {
		Company company = em.find(Company.class, acmeId);
		Country country = em.find(Country.class, rwandaId);
		ProductType crop = em.find(ProductType.class, coffeeProductTypeId);
		java.util.Map<Long, Long> expectedPlots = new java.util.HashMap<>();
		for (int i = 0; i < 70; i++) {
			UserCustomer farmer = farmer(company, "Batch", "Farmer" + i, country, crop);
			Plot plot = plot(farmer, crop, "Batch plot " + i, "batch-geo-" + i);
			em.flush();
			expectedPlots.put(farmer.getId(), plot.getId());
		}
		em.clear();
		MvcResult result;
		int statements;
		try (var sample = DeliveryExportSqlObserver.start()) {
			result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/exportFarmerData")
					.cookie(aliceSession)).andReturn();
			statements = sample.statements();
		}
		assertEquals(200, result.getResponse().getStatus(), body(result));
		assertTrue(statements < 90, "export should batch queries across farmers; observed " + statements);
		boolean foundGeoJson = false;
		boolean foundWorkbook = false;
		try (ZipInputStream entries = new ZipInputStream(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
			ZipEntry entry;
			while ((entry = entries.getNextEntry()) != null) {
				byte[] contents = entries.readAllBytes();
				if (entry.getName().equals("geodata.geojson")) {
					foundGeoJson = true;
					var features = FeatureCollection.fromJson(new String(contents, StandardCharsets.UTF_8)).features();
					for (var feature : features) {
						Long farmerId = feature.getNumberProperty("farmerID").longValue();
						if (expectedPlots.containsKey(farmerId)) {
							assertEquals(expectedPlots.remove(farmerId), feature.getNumberProperty("plotID").longValue());
						}
					}
				} else if (entry.getName().equals("farmers.xlsx")) {
					foundWorkbook = true;
					try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(contents))) {
						assertTrue(workbook.getSheetAt(0).getPhysicalNumberOfRows() >= 72);
					}
				}
			}
		}
		assertTrue(expectedPlots.isEmpty(), "every farmer's plot should be exported");
		assertTrue(foundGeoJson && foundWorkbook);
	}

	@Test
	@DisplayName("Alice can export her own company's farmer data")
	void ownCompanyFarmerExportIsDownloadable() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/exportFarmerData")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));

		byte[] zip = result.getResponse().getContentAsByteArray();
		assertEquals(MediaType.APPLICATION_OCTET_STREAM_VALUE, result.getResponse().getContentType());
		assertTrue(zip.length > 0, "the export should not be empty");
		assertEquals('P', (char) zip[0], "the export should be a zip archive");
		assertEquals('K', (char) zip[1], "the export should be a zip archive");
	}


	@Test
	@DisplayName("Alice can export farmer data in every supported language")
	void farmerExportIsDownloadableInEverySupportedLanguage() throws Exception {

		for (Language language : Language.values()) {

			MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/exportFarmerData")
							.header("language", language.name())
							.cookie(aliceSession))
					.andReturn();

			assertEquals(200, result.getResponse().getStatus(),
					"the farmer export failed for " + language + ": " + body(result));

			assertEquals(List.of(translated("export.farmers.sheet.name", language),
							translated("export.plots.sheet.name", language)),
					farmerExportSheetNames(result.getResponse().getContentAsByteArray()),
					"the farmer export did not name its sheets from the " + language + " bundle");
		}
	}

	@Test
	@DisplayName("Bob cannot export the farmer data of a company he does not belong to")
	void foreignCompanyFarmerExportIsRejected() throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/exportFarmerData")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "the farmer export of another tenant");

		byte[] payload = result.getResponse().getContentAsByteArray();
		assertFalse(payload.length > 1 && payload[0] == 'P' && payload[1] == 'K',
				"a zip of another tenant's farmer register was downloaded");
	}

	// ------------------------------------------------------------------ incomplete records

	@Test
	@DisplayName("A farmer without an address or a gender, which the API accepts, does not break the farmer export")
	void farmerWithoutAddressOrGenderDoesNotBreakTheExport() throws Exception {

		MvcResult added = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"type\":\"FARMER\",\"name\":\"Bare\",\"surname\":\"Minimum\"}")
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, added.getResponse().getStatus(), body(added));

		assertFarmerExportIsAZip("one farmer without an address or a gender");
	}

	@Test
	@DisplayName("A farmer stored without a country is still listed, readable and exportable, and can be fixed")
	void farmerStoredWithoutCountryIsReadableExportableAndFixable() throws Exception {

		UserCustomer stored = farmer(em.find(Company.class, acmeId), "Old", "Countryless", null,
				em.find(ProductType.class, coffeeProductTypeId));
		em.flush();
		em.clear();
		Long storedId = stored.getId();

		MvcResult list = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/FARMER")
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, list.getResponse().getStatus(), body(list));
		assertTrue(body(list).contains("Countryless"), "the farmer without a country should be listed");

		MvcResult one = mockMvc.perform(get("/api/company/userCustomers/" + storedId)
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, one.getResponse().getStatus(), body(one));

		assertFarmerExportIsAZip("one farmer stored without a country");

		// Fixed the way the UIs edit a farmer: the record as the API returns it, now with a country.
		ObjectNode asReturned = (ObjectNode) new ObjectMapper().readTree(body(one)).get("data");
		((ObjectNode) asReturned.get("location").get("address")).putObject("country").put("id", rwandaId);

		MvcResult fixed = mockMvc.perform(put("/api/company/userCustomers/edit")
						.contentType(MediaType.APPLICATION_JSON)
						.content(asReturned.toString())
						.cookie(aliceSession))
				.andReturn();
		assertEquals(200, fixed.getResponse().getStatus(), body(fixed));

		em.flush();
		em.clear();
		assertEquals(rwandaId, em.find(UserCustomer.class, storedId).getUserCustomerLocation().getAddress().getCountry().getId(),
				"adding the country should fix the stored record");
	}

	@Test
	@DisplayName("An address without a country is rejected as an invalid request, not as an internal error")
	void addressWithoutCountryIsRejectedAsInvalid() throws Exception {

		long before = farmersWithSurname("Nocountry");

		MvcResult added = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"type\":\"FARMER\",\"name\":\"Address\",\"surname\":\"Nocountry\",\"gender\":\"MALE\","
								+ "\"location\":{\"address\":{\"city\":\"Nyabihu\"}}}")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, added.getResponse().getStatus(),
				"a new farmer whose address has no country must be rejected as an invalid request: " + body(added));
		assertTrue(body(added).contains("INVALID_REQUEST"), body(added));
		assertEquals(before, farmersWithSurname("Nocountry"), "a rejected farmer must not be stored");

		MvcResult edited = mockMvc.perform(put("/api/company/userCustomers/edit")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"id\":" + acmeFarmerId + ",\"type\":\"FARMER\",\"name\":\"" + FARMER_NAME + "\","
								+ "\"surname\":\"Renamed\",\"location\":{\"address\":{\"city\":\"Nyabihu\"}}}")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(400, edited.getResponse().getStatus(),
				"an edit that leaves the address without a country must be rejected as an invalid request: " + body(edited));

		em.flush();
		em.clear();
		assertEquals(FARMER_SURNAME, em.find(UserCustomer.class, acmeFarmerId).getSurname(),
				"a rejected edit must not change the farmer");
	}

	@Test
	@DisplayName("Adding and editing a farmer each run in their own transaction")
	void farmerWritesAreTransactional() {

		// These tests run inside a test transaction, so a missing @Transactional on the service would
		// go unnoticed here and only fail in production (TransactionRequiredException on persist).
		for (String method : List.of("addUserCustomer", "updateUserCustomer")) {
			boolean transactional = Arrays.stream(CompanyService.class.getMethods())
					.filter(m -> m.getName().equals(method))
					.anyMatch(m -> m.isAnnotationPresent(jakarta.transaction.Transactional.class));
			assertTrue(transactional, "CompanyService." + method + " must be @Transactional");
		}
	}

	// ------------------------------------------------------------------ writes

	@Test
	@DisplayName("Bob cannot add a farmer to a company he does not belong to")
	void farmerCannotBeAddedToForeignCompany() throws Exception {

		long before = farmersWithSurname("ByBob");

		MvcResult result = mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"type\":\"FARMER\",\"name\":\"Planted\",\"surname\":\"ByBob\"}")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "planting a farmer in another tenant's register");
		assertEquals(before, farmersWithSurname("ByBob"),
				"a refused add must not create a farmer");
	}

	@Test
	@DisplayName("Bob cannot edit a farmer of another tenant by putting their id in the body")
	void foreignFarmerCannotBeEdited() throws Exception {

		MvcResult result = mockMvc.perform(put("/api/company/userCustomers/edit")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"id\":" + acmeFarmerId + ",\"type\":\"FARMER\","
								+ "\"name\":\"Overwritten\",\"surname\":\"ByBob\"}")
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "editing another tenant's farmer");

		em.flush();
		em.clear();
		UserCustomer stored = em.find(UserCustomer.class, acmeFarmerId);
		assertEquals(FARMER_NAME, stored.getName(),
				"the farmer's own company owns this record; a stranger's edit must not stick");
		assertEquals(FARMER_SURNAME, stored.getSurname(),
				"the farmer's own company owns this record; a stranger's edit must not stick");
		assertEquals("uwaseacmeonly@farmers.test", stored.getEmail(),
				"the farmer's own company owns this record; a stranger's edit must not stick");
		assertEquals(BANK_ACCOUNT, stored.getBank().getAccountNumber(),
				"the farmer's own company owns this record; a stranger's edit must not stick");
	}

	@Test
	@DisplayName("Bob cannot delete a farmer of another tenant")
	void foreignFarmerCannotBeDeleted() throws Exception {

		MvcResult result = mockMvc.perform(delete("/api/company/userCustomers/" + acmeFarmerId)
						.cookie(bobSession))
				.andReturn();

		assertRefused(result, "deleting another tenant's farmer");

		em.flush();
		em.clear();
		assertNotNull(em.find(UserCustomer.class, acmeFarmerId),
				"the farmer must survive a refused delete");
		assertNotNull(em.find(Plot.class, acmePlotId),
				"the farmer's plot must survive a refused delete");
	}

	@Test
	@DisplayName("Alice can delete her own farmer and its plots")
	void deleteFarmerSuccessRemovesIt() throws Exception {

		MvcResult result = mockMvc.perform(delete("/api/company/userCustomers/" + acmeSecondFarmerId)
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), body(result));
		em.flush();
		em.clear();
		assertNull(em.find(UserCustomer.class, acmeSecondFarmerId),
				"the deleted farmer must be gone");
		assertNull(em.find(Plot.class, acmeSecondFarmerPlotId),
				"the farmer's plots must be removed with it");
		assertNotNull(em.find(UserCustomer.class, acmeFarmerId),
				"deleting one farmer must not remove another");
	}

	// ------------------------------------------------------------------ no session at all

	@Test
	@DisplayName("None of the farmer or plot endpoints answer without a session")
	void anonymousCallersAreRefused() throws Exception {

		List<String> guarded = List.of(
				"/api/company/userCustomers/" + acmeFarmerId,
				"/api/company/userCustomers/" + acmeId + "/FARMER",
				"/api/company/userCustomers/" + acmeId + "/plots",
				"/api/company/userCustomers/" + acmeId + "/exportFarmerData",
				"/api/company/userCustomers/" + acmeFarmerId + "/exportGeoData");

		for (String path : guarded) {
			MvcResult result = mockMvc.perform(get(path)).andReturn();

			assertEquals(401, result.getResponse().getStatus(),
					path + " answered an anonymous caller with " + result.getResponse().getStatus());
			assertDoesNotLeak(result, FARMER_SURNAME, BANK_ACCOUNT, PLOT_GEO_ID);
		}
	}

	@Test
	@DisplayName("Farmer writes refuse anonymous callers without changing rows")
	void farmerWritesRefuseAnonymousCallers() throws Exception {

		long plotsBefore = plotCount(acmeFarmerId);

		MockMultipartFile upload = new MockMultipartFile(
				"file", "boundary.geojson", "application/geo+json",
				("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{},"
						+ "\"geometry\":{\"type\":\"Point\",\"coordinates\":[30.1,-1.9]}}]}")
						.getBytes(StandardCharsets.UTF_8));

		List<MvcResult> results = List.of(
				mockMvc.perform(post("/api/company/userCustomers/add/" + acmeId)
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"type\":\"FARMER\",\"name\":\"Anonymous\",\"surname\":\"AnonymousInjected\","
										+ "\"location\":{\"address\":{\"country\":{\"id\":" + rwandaId + "}}}}"))
						.andReturn(),
				mockMvc.perform(put("/api/company/userCustomers/edit")
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"id\":" + acmeFarmerId + ",\"type\":\"FARMER\",\"name\":\"Anonymous\","
										+ "\"surname\":\"AnonymousInjected\",\"email\":\"anonymous@test.invalid\","
										+ "\"location\":{\"address\":{\"country\":{\"id\":" + rwandaId + "}}}}"))
						.andReturn(),
				mockMvc.perform(delete("/api/company/userCustomers/" + acmeFarmerId))
						.andReturn(),
				mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId + "/plots/add")
								.contentType(MediaType.APPLICATION_JSON)
								.content(newPlotJson("Anonymous Plot")))
						.andReturn(),
				mockMvc.perform(post("/api/company/userCustomers/" + acmeFarmerId
								+ "/plots/" + acmePlotId + "/updateGeoID"))
						.andReturn(),
				mockMvc.perform(multipart("/api/company/userCustomers/" + acmeFarmerId + "/uploadGeoData")
								.file(upload))
						.andReturn()
		);

		for (MvcResult result : results) {
			assertEquals(401, result.getResponse().getStatus(),
					"an anonymous write answered with " + result.getResponse().getStatus() + ": " + body(result));
			assertDoesNotLeak(result, FARMER_SURNAME, BANK_ACCOUNT, PLOT_GEO_ID);
		}

		em.flush();
		em.clear();
		assertEquals(0L, farmersWithSurname("AnonymousInjected"),
				"an anonymous add must not create a farmer");
		UserCustomer stored = em.find(UserCustomer.class, acmeFarmerId);
		assertNotNull(stored, "an anonymous delete must not remove the farmer");
		assertEquals(FARMER_NAME, stored.getName(), "an anonymous edit must not change the farmer");
		assertEquals(FARMER_SURNAME, stored.getSurname(), "an anonymous edit must not change the farmer");
		assertEquals("uwaseacmeonly@farmers.test", stored.getEmail(),
				"an anonymous edit must not change the farmer");
		assertEquals(BANK_ACCOUNT, stored.getBank().getAccountNumber(),
				"an anonymous edit must not change the farmer");
		assertEquals(plotsBefore, plotCount(acmeFarmerId),
				"anonymous plot writes must not create a plot");
		assertEquals(PLOT_GEO_ID, em.find(Plot.class, acmePlotId).getGeoId(),
				"an anonymous refresh must not change the GeoID");
	}

	// ------------------------------------------------------------------ assertions

	/** A refusal is 403 -- {@code ApiStatus.UNAUTHORIZED} -- and not a 200, a 404 or a crash. */
	private void assertRefused(MvcResult result, String what) throws Exception {
		assertEquals(403, result.getResponse().getStatus(),
				"a stranger asked for " + what + " and the API answered "
						+ result.getResponse().getStatus() + ": " + body(result));
	}

	private void assertDoesNotLeak(MvcResult result, String... markers) throws Exception {
		String body = body(result);
		for (String marker : markers) {
			assertFalse(body.contains(marker),
					"the response disclosed " + marker + " to a caller who should not see it: " + body);
		}
	}

	private String body(MvcResult result) throws Exception {
		return result.getResponse().getContentAsString();
	}

	private String translated(String key, Language language) {
		return TranslateTools.getTranslatedValue(messageSource, key, language);
	}

	private List<String> farmerExportSheetNames(byte[] zip) throws Exception {
		try (ZipInputStream entries = new ZipInputStream(new ByteArrayInputStream(zip))) {
			for (ZipEntry entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
				if ("farmers.xlsx".equals(entry.getName())) {
					try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(entries.readAllBytes()))) {
						List<String> names = new ArrayList<>();
						for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
							names.add(workbook.getSheetName(i));
						}
						return names;
					}
				}
			}
		}
		throw new AssertionError("farmers.xlsx is missing from the export");
	}

	/**
	 * Counts a farmer's plots with a query rather than through {@code UserCustomer.getPlots()}.
	 * {@code CompanyService.createUserCustomerPlot} persists the plot with its farmer set but never
	 * adds it to the farmer's collection, so a collection already loaded in this transaction would
	 * not show the new row. A query is flushed against the database and always would.
	 */
	private long plotCount(Long farmerId) {
		return em.createQuery("select count(p) from Plot p where p.farmer.id = :farmerId", Long.class)
				.setParameter("farmerId", farmerId)
				.getSingleResult();
	}

	private long plotsWithClientRequestId(String clientRequestId) {
		return em.createQuery("SELECT COUNT(p) FROM Plot p WHERE p.clientRequestId = :clientRequestId", Long.class)
				.setParameter("clientRequestId", clientRequestId)
				.getSingleResult();
	}

	private Plot importedPlot(String name) {
		return em.createQuery("select p from Plot p join fetch p.coordinates where p.farmer.id = :farmerId "
						+ "and p.plotName = :name", Plot.class)
				.setParameter("farmerId", acmeFarmerId)
				.setParameter("name", name)
				.getSingleResult();
	}

	// ------------------------------------------------------------------ fixture helpers

	private Company company(String name) {
		Company c = new Company();
		c.setName(name);
		c.setStatus(CompanyStatus.ACTIVE);
		em.persist(c);
		return c;
	}

	private User user(String email, String name, String surname) {
		User u = new User();
		u.setEmail(email);
		u.setName(name);
		u.setSurname(surname);
		u.setPassword("not-used-in-this-test");
		u.setRole(UserRole.USER);
		u.setStatus(UserStatus.ACTIVE);
		em.persist(u);
		return u;
	}

	private void enroll(User user, Company company) {
		CompanyUser cu = new CompanyUser();
		cu.setUser(user);
		cu.setCompany(company);
		cu.setRole(CompanyUserRole.COMPANY_ADMIN);
		em.persist(cu);
		company.getUsers().add(cu);
	}

	/**
	 * A farmer complete enough for the Excel export, which reads the address, the country and the
	 * gender without checking any of them for null.
	 */
	private void assertFarmerExportIsAZip(String withWhat) throws Exception {

		MvcResult result = mockMvc.perform(get("/api/company/userCustomers/" + acmeId + "/exportFarmerData")
						.cookie(aliceSession))
				.andReturn();

		assertEquals(200, result.getResponse().getStatus(), "the farmer export failed with " + withWhat + ": " + body(result));
		byte[] zip = result.getResponse().getContentAsByteArray();
		assertTrue(zip.length > 1 && zip[0] == 'P' && zip[1] == 'K', "the export should be a zip archive");
	}

	private long farmersWithSurname(String surname) {
		return em.createQuery("SELECT COUNT(uc) FROM UserCustomer uc WHERE uc.surname = :surname", Long.class)
				.setParameter("surname", surname)
				.getSingleResult();
	}

	private long farmersWithClientRequestId(String clientRequestId) {
		return em.createQuery("SELECT COUNT(uc) FROM UserCustomer uc WHERE uc.clientRequestId = :clientRequestId", Long.class)
				.setParameter("clientRequestId", clientRequestId)
				.getSingleResult();
	}

	private UserCustomer farmer(Company company, String name, String surname, Country country, ProductType crop) {

		Address address = new Address();
		address.setAddress("Kigali-Nyabihu road");
		address.setCity("Nyabihu");
		address.setState("Western Province");
		address.setVillage("Rurembo");
		address.setCell("Kabatezi");
		address.setSector("Jenda");
		address.setZip("0000");
		address.setOtherAddress("near the washing station");
		address.setCountry(country);

		UserCustomerLocation location = new UserCustomerLocation();
		location.setAddress(address);
		location.setLatitude(Double.parseDouble(PLOT_LATITUDE));
		location.setLongitude(Double.parseDouble(PLOT_LONGITUDE));
		location.setPubliclyVisible(Boolean.FALSE);
		em.persist(location);

		UserCustomer farmer = new UserCustomer();
		farmer.setCompany(company);
		farmer.setType(UserCustomerType.FARMER);
		farmer.setName(name);
		farmer.setSurname(surname);
		farmer.setEmail(surname.toLowerCase() + "@farmers.test");
		farmer.setPhone("+250780000000");
		farmer.setGender(Gender.FEMALE);
		farmer.setHasSmartphone(Boolean.FALSE);
		farmer.setUserCustomerLocation(location);

		BankInformation bank = new BankInformation();
		bank.setAccountHolderName(name + " " + surname);
		bank.setBankName("Banque Populaire");
		bank.setAccountNumber("UNSET");
		farmer.setBank(bank);

		FarmInformation farm = new FarmInformation();
		farm.setAreaUnit("ha");
		farm.setOrganic(Boolean.TRUE);
		farm.setTotalCultivatedArea(new BigDecimal("2.75"));
		farm.setAreaOrganicCertified(new BigDecimal("1.50"));
		farmer.setFarm(farm);

		em.persist(farmer);

		if (crop != null) {
			UserCustomerProductType farmerCrop = new UserCustomerProductType();
			farmerCrop.setUserCustomer(farmer);
			farmerCrop.setProductType(crop);
			em.persist(farmerCrop);
			farmer.getProductTypes().add(farmerCrop);
		}

		return farmer;
	}

	private Long farmerWithoutProductType() {

		Company acme = em.find(Company.class, acmeId);
		Country rwanda = em.find(Country.class, rwandaId);

		return farmer(acme, "No", "ProductType", rwanda, null).getId();
	}

	/** A four-corner boundary, the shape the mobile app records when a farm is walked. */
	private Plot plot(UserCustomer farmer, ProductType crop, String plotName, String geoId) {

		Plot plot = new Plot();
		plot.setFarmer(farmer);
		plot.setCrop(crop);
		plot.setPlotName(plotName);
		plot.setGeoId(geoId);
		plot.setUnit("ha");
		plot.setSize(2.75);
		plot.setNumberOfPlants(900);

		double lat = Double.parseDouble(PLOT_LATITUDE);
		double lng = Double.parseDouble(PLOT_LONGITUDE);

		List<PlotCoordinate> corners = new ArrayList<>();
		corners.add(corner(plot, lat, lng));
		corners.add(corner(plot, lat + 0.0010, lng));
		corners.add(corner(plot, lat + 0.0010, lng + 0.0010));
		corners.add(corner(plot, lat, lng + 0.0010));
		plot.setCoordinates(corners);

		em.persist(plot);
		farmer.getPlots().add(plot);

		return plot;
	}

	private PlotCoordinate corner(Plot plot, double latitude, double longitude) {
		PlotCoordinate coordinate = new PlotCoordinate();
		coordinate.setPlot(plot);
		coordinate.setLatitude(latitude);
		coordinate.setLongitude(longitude);
		return coordinate;
	}

	/**
	 * Two corners, not three. {@code CompanyService.generatePlotGeoID} only calls out to the AgStack
	 * registry for a ring of three or more, and the test profile has no AgStack credentials, so a
	 * two-point plot keeps the write path off the network and the test deterministic.
	 */
	private String newPlotJson(String plotName) {
		return "{\"plotName\":\"" + plotName + "\","
				+ "\"crop\":{\"id\":" + coffeeProductTypeId + "},"
				+ "\"numberOfPlants\":120,"
				+ "\"unit\":\"ha\","
				+ "\"size\":1.25,"
				+ "\"coordinates\":["
				+ "{\"latitude\":-1.9500000,\"longitude\":30.0700000},"
				+ "{\"latitude\":-1.9510000,\"longitude\":30.0710000}"
				+ "]}";
	}

	private String newPolygonPlotJson(String plotName) {
		return newPlotJson(plotName).replace(
				"{\"latitude\":-1.9510000,\"longitude\":30.0710000}]}",
				"{\"latitude\":-1.9510000,\"longitude\":30.0710000},"
						+ "{\"latitude\":-1.9520000,\"longitude\":30.0720000}]}");
	}

	/** A real access cookie, issued the way the login endpoint issues it. */
	private Cookie sessionCookie(User user) {
		return new Cookie(accessCookieName, tokenService.createAccessToken(user));
	}
}
