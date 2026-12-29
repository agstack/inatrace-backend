package com.abelium.inatrace.components.company;

import com.abelium.inatrace.configuration.SafeExceptionLog;

import com.abelium.inatrace.api.*;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.agstack.AgStackClientService;
import com.abelium.inatrace.components.agstack.api.ApiRegisterFieldBoundaryResponse;
import com.abelium.inatrace.components.common.BaseService;
import com.abelium.inatrace.components.common.CommonService;
import com.abelium.inatrace.components.common.api.ApiCertification;
import com.abelium.inatrace.components.common.api.ApiCountry;
import com.abelium.inatrace.components.company.api.*;
import com.abelium.inatrace.components.company.mappers.CompanyCustomerMapper;
import com.abelium.inatrace.components.company.mappers.PlotMapper;
import com.abelium.inatrace.components.company.types.CompanyAction;
import com.abelium.inatrace.components.product.ProductTypeMapper;
import com.abelium.inatrace.components.product.api.ApiFarmPlantInformation;
import com.abelium.inatrace.components.product.api.ApiListCustomersRequest;
import com.abelium.inatrace.components.product.api.ApiProductType;
import com.abelium.inatrace.components.user.UserQueries;
import com.abelium.inatrace.components.user.api.ApiUserBase;
import com.abelium.inatrace.components.value_chain.ValueChainMapper;
import com.abelium.inatrace.components.value_chain.api.ApiValueChain;
import com.abelium.inatrace.db.entities.codebook.ProductType;
import com.abelium.inatrace.db.entities.common.*;
import com.abelium.inatrace.db.entities.company.Company;
import com.abelium.inatrace.db.entities.company.CompanyCustomer;
import com.abelium.inatrace.db.entities.company.CompanyUser;
import com.abelium.inatrace.db.entities.product.ProductCompany;
import com.abelium.inatrace.db.entities.value_chain.CompanyValueChain;
import com.abelium.inatrace.db.entities.value_chain.ValueChain;
import com.abelium.inatrace.security.service.CustomUserDetails;
import com.abelium.inatrace.security.utils.PermissionsUtil;
import com.abelium.inatrace.tools.*;
import com.abelium.inatrace.types.*;
import com.abelium.inatrace.tools.SearchTools;
import com.mapbox.geojson.Feature;
import com.mapbox.geojson.FeatureCollection;
import com.mapbox.geojson.Point;
import com.mapbox.geojson.Polygon;
import com.mapbox.turf.TurfMeasurement;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.transaction.Transactional;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.web.multipart.MultipartFile;
import org.torpedoquery.jakarta.jpa.OnGoingLogicalCondition;
import org.torpedoquery.jakarta.jpa.Torpedo;
import org.torpedoquery.jakarta.jpa.Function;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Lazy
@Service
public class CompanyService extends BaseService {

	private static final double SQUARE_METRES_PER_HECTARE = 10_000d;

	@Autowired
	private CompanyApiTools companyApiTools;

	@Autowired
	private CompanyQueries companyQueries;

	@Autowired
	private UserQueries userQueries;

	@Autowired
	private CommonService commonService;

	@Autowired
	private AgStackClientService agStackClientService;

	@Autowired
	private MessageSource messageSource;

	/**
	 * Decimal precision for coordinates entered through existing non-import flows. Imported plot
	 * coordinates retain their original precision so distinct boundaries are not merged and a
	 * resolved GeoID continues to describe the geometry supplied by its registry.
	 */
	private static final int COORDINATE_DECIMAL_PLACES = 6;

	private Company companyListQueryObject(ApiListCompaniesRequest request) {
		Company cProxy = Torpedo.from(Company.class);

		OnGoingLogicalCondition condition = Torpedo.condition();
		if (StringUtils.isNotBlank(request.name)) {
			condition = condition.and(SearchTools.normalized(cProxy.getName())).like().startsWith(SearchTools.normalize(request.name));
		}
		if (request.status != null) {
			condition = condition.and(cProxy.getStatus()).eq(request.status);
		}
		Torpedo.where(condition);
		switch (request.sortBy) {
			case "name":
				QueryTools.orderBy(request.sort, cProxy.getName());
				break;
			case "status":
				QueryTools.orderBy(request.sort, cProxy.getStatus());
				break;
			default:
				QueryTools.orderBy(request.sort, cProxy.getId());
		}
		return cProxy;
	}

	@Transactional
	public ApiPaginatedList<ApiCompanyListResponse> listCompanies(ApiListCompaniesRequest request) {
		return PaginationTools.createPaginatedResponse(em, request, () -> companyListQueryObject(request),
				CompanyApiTools::toApiCompanyListResponse);
	}

	private Company userCompanyListQueryObject(Long userId,
			ApiListCompaniesRequest request) {

		CompanyUser cuProxy = Torpedo.from(CompanyUser.class);

		Company cProxy = Torpedo.innerJoin(cuProxy.getCompany());
		OnGoingLogicalCondition condition = Torpedo.condition();
		condition = condition.and(cuProxy.getUser().getId()).eq(userId);
		if (StringUtils.isNotBlank(request.name)) {
			condition = condition.and(SearchTools.normalized(cProxy.getName())).like().startsWith(SearchTools.normalize(request.name));
		}
		if (request.status != null) {
			condition = condition.and(cProxy.getStatus()).eq(request.status);
		}

		Torpedo.where(condition);

		switch (request.sortBy) {
			case "name":
				QueryTools.orderBy(request.sort, cProxy.getName());
				break;
			case "status":
				QueryTools.orderBy(request.sort, cProxy.getStatus());
				break;
			default:
				QueryTools.orderBy(request.sort, cProxy.getId());
		}

		return cProxy;
	}

	public ApiPaginatedList<ApiCompanyListResponse> listUserCompanies(Long userId, ApiListCompaniesRequest request) {
		return PaginationTools.createPaginatedResponse(em, request, () -> userCompanyListQueryObject(userId, request),
				CompanyApiTools::toApiCompanyListResponse);
	}

	@Transactional
	public ApiBaseEntity createCompany(Long userId, ApiCompany request) throws ApiException {

		User user = Queries.get(em, User.class, userId);
		Company company = new Company();
		CompanyUser companyUser = new CompanyUser();

		companyApiTools.updateCompany(userId, company, request, null);
		em.persist(company);

		companyUser.setUser(user);
		companyUser.setCompany(company);
		companyUser.setRole(CompanyUserRole.COMPANY_ADMIN);
		em.persist(companyUser);

		if (request.valueChains != null) {
			// update value chains
			companyApiTools.updateCompanyValueChains(request, company);
		}

		return new ApiBaseEntity(company);
	}

	@Transactional
	public ApiCompanyGet getCompany(CustomUserDetails authUser, long id, Language language) throws ApiException {

		Company c = companyQueries.fetchCompany(id);
		List<ApiCompanyUser> users = companyQueries.fetchUsersForCompany(id);

		PermissionsUtil.checkUserIfCompanyEnrolledOrSystemAdmin(c.getUsers().stream().toList(), authUser);

		List<ApiValueChain> valueChains = companyQueries.fetchCompanyValueChains(id);

		List<CompanyAction> actions = new ArrayList<>();
		actions.add(CompanyAction.VIEW_COMPANY_PROFILE);
		actions.add(CompanyAction.UPDATE_COMPANY_PROFILE);

		if (authUser.getUserRole() == UserRole.SYSTEM_ADMIN) {
			switch (c.getStatus()) {
				case REGISTERED:
					actions.addAll(Arrays.asList(CompanyAction.ACTIVATE_COMPANY, CompanyAction.DEACTIVATE_COMPANY));
					break;
				case ACTIVE:
					actions.add(CompanyAction.DEACTIVATE_COMPANY);
					break;
				case DEACTIVATED:
					actions.add(CompanyAction.ACTIVATE_COMPANY);
					break;
			}
			actions.add(CompanyAction.ADD_USER_TO_COMPANY);
			if (!users.isEmpty()) {
				actions.add(CompanyAction.REMOVE_USER_FROM_COMPANY);
				actions.add(CompanyAction.SET_USER_COMPANY_ROLE);
			}
			actions.add(CompanyAction.MERGE_TO_COMPANY);
		}

		return companyApiTools.toApiCompanyGet(authUser.getUserId(), c, language, actions, users, valueChains);
	}

	public ApiCompanyOnboardingState getCompanyOnboardingState(CustomUserDetails authUser, long id) throws ApiException {

		Company c = companyQueries.fetchCompany(id);
		PermissionsUtil.checkUserIfCompanyEnrolledOrSystemAdmin(c.getUsers().stream().toList(), authUser);

		Long countProducts = em.createNamedQuery("Product.countCompanyCreatedProducts", Long.class)
				.setParameter("companyId", id).getSingleResult();
		Long countFacilities = em.createNamedQuery("Facility.countCompanyFacilities", Long.class)
				.setParameter("companyId", id).getSingleResult();
		Long countProcessingActions = em.createNamedQuery("ProcessingAction.countCompanyProcessingActions", Long.class)
				.setParameter("companyId", id).getSingleResult();
		Long countFarmers = em.createNamedQuery("UserCustomer.countCompanyFarmers", Long.class)
				.setParameter("companyId", id).getSingleResult();

		ApiCompanyOnboardingState state = new ApiCompanyOnboardingState();
		state.setHasCreatedProduct(countProducts > 0);
		state.setHasCreatedFacility(countFacilities > 0);
		state.setHasCreatedProcessingAction(countProcessingActions > 0);
		state.setHasAddedFarmers(countFarmers > 0);

		return state;
	}

	public ApiCompanyName getCompanyName(CustomUserDetails authUser, long id) throws ApiException {

		Company c = companyQueries.fetchCompany(id);

		PermissionsUtil.checkUserIfCompanyEnrolledOrSystemAdmin(c.getUsers().stream().toList(), authUser);

		return companyApiTools.toApiCompanyName(c);
	}

	public List<ApiCompanyUser> getCompanyUsers(Long id, CustomUserDetails user) throws ApiException {

		// Validate that company exists with the provided ID and that request user is enrolled in this company
		Company company = companyQueries.fetchCompany(id);
		PermissionsUtil.checkUserIfCompanyEnrolledOrSystemAdmin(company.getUsers().stream().toList(), user);

		return companyQueries.fetchUsersForCompany(id);
	}

	/** Look up one active account by its complete email for company membership administration. */
	public List<ApiUserBase> findCompanyUserCandidate(Long companyId, String email, CustomUserDetails user) throws ApiException {
		Company company = companyQueries.fetchCompany(companyId);
		if (user.getUserRole() == UserRole.REGIONAL_ADMIN) {
			PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);
		} else if (user.getUserRole() != UserRole.SYSTEM_ADMIN && !isCompanyAdmin(user, companyId)) {
			throw new ApiException(ApiStatus.UNAUTHORIZED, "User doesn't have required permission!");
		}
		String normalized = email == null ? "" : email.trim();
		if (normalized.length() > 254 || !normalized.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "A complete email address is required");
		}
		List<User> users = em.createQuery("SELECT u FROM User u WHERE LOWER(u.email) = LOWER(:email) AND u.status = :status", User.class)
				.setParameter("email", normalized).setParameter("status", UserStatus.ACTIVE).setMaxResults(2).getResultList();
		if (users.size() != 1) return List.of();
		User found = users.get(0);
		ApiUserBase candidate = new ApiUserBase();
		candidate.setId(found.getId());
		candidate.setEmail(found.getEmail());
		candidate.setName(found.getName());
		candidate.setSurname(found.getSurname());
		return List.of(candidate);
	}

	@Transactional
	public void updateCompany(CustomUserDetails authUser, ApiCompanyUpdate ac) throws ApiException {
		Company c = companyQueries.fetchCompany(authUser, ac.id);

		// Check that the user is company enrolled and Company admin
		PermissionsUtil.checkUserIfCompanyEnrolledAndAdminOrSystemAdmin(c.getUsers().stream().toList(), authUser);

		companyApiTools.updateCompanyWithUsers(authUser.getUserId(), c, ac);

		if (ac.valueChains != null) {
			// update value chains
			companyApiTools.updateCompanyValueChains(ac, c);
		}
	}

	@Transactional
	public void executeAction(CustomUserDetails authUser, ApiCompanyActionRequest request, CompanyAction action) throws ApiException {

		Company c = companyQueries.fetchCompany(request.companyId);

		// Check if requesting user is authorized for the company
		if (authUser.getUserRole() == UserRole.REGIONAL_ADMIN) {
			PermissionsUtil.checkUserIfCompanyEnrolled(c.getUsers().stream().toList(), authUser);

			// Check if action is 'DEACTIVATE_COMPANY' or 'MERGE_TO_COMPANY' - this is not allowed by the Regional admin
			if (action == CompanyAction.DEACTIVATE_COMPANY || action == CompanyAction.MERGE_TO_COMPANY) {
				throw new ApiException(ApiStatus.UNAUTHORIZED, "Regional admin not authorized!");
			}

		} else if (authUser.getUserRole() != UserRole.SYSTEM_ADMIN && !isCompanyAdmin(authUser, c.getId())) {
			throw new ApiException(ApiStatus.UNAUTHORIZED, "User doesn't have required permission!");
		}

		switch (action) {
			case ACTIVATE_COMPANY:
				activateCompany(c);
				break;
			case DEACTIVATE_COMPANY:
				deactivateCompany(c);
				break;
			case ADD_USER_TO_COMPANY:
				addUserToCompany(request.userId, c, request.companyUserRole);
				break;
			case SET_USER_COMPANY_ROLE:
				setUserCompanyRole(request.userId, c, request.companyUserRole);
				break;
			case REMOVE_USER_FROM_COMPANY:
				removeUserFromCompany(request.userId, c);
				break;
			case MERGE_TO_COMPANY:
				// Merging adds every member of this company to the other one, so administering this
				// company is not enough: unless they are a system admin, the caller must also be an
				// admin of the company they merge into.
				if (authUser.getUserRole() != UserRole.SYSTEM_ADMIN && !isCompanyAdmin(authUser, request.otherCompanyId)) {
					throw new ApiException(ApiStatus.UNAUTHORIZED, "User doesn't have required permission!");
				}
				mergeToCompany(c, request.otherCompanyId);
				break;
			default:
				throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid action");
		}
	}

	public ApiUserCustomer getUserCustomer(Long id, CustomUserDetails user, Language language) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);

		return companyApiTools.toApiUserCustomer(userCustomer, user.getUserId(), language);
	}

	/**
	 * Whether the farmer being imported already exists in the same company.
	 *
	 * <p>A farmer matches on the company's own internal id when one is supplied, and otherwise on
	 * name, surname and city. City replaces village because village is very often left blank in
	 * submitted spreadsheets, which made every such row look new and duplicated the farmer on each
	 * import. Both queries are scoped to the company, so an unrelated tenant's farmer of the same
	 * name is not treated as a duplicate.
	 */
	public boolean existsUserCustomer(ApiUserCustomer apiUserCustomer) {
		return !findMatchingUserCustomers(apiUserCustomer).isEmpty();
	}

	/**
	 * Apply a verified import in a fresh transaction, acquiring the lock only after parsing.
	 *
	 * <p>The company row is locked with a scalar query instead of {@code em.find(..., PESSIMISTIC_WRITE)}:
	 * PostgreSQL cannot apply {@code FOR UPDATE} through the eager to-one joins of the company graph, so
	 * Hibernate falls back to follow-on locking and fails while building the lock. The scalar lock still
	 * serializes imports of one company and leaves the graph to a normal read.
	 */
	@Transactional(Transactional.TxType.REQUIRES_NEW)
	public void applyConfirmedFarmerImport(Long companyId, Long documentId, ApiUserCustomer source,
	                                       CustomUserDetails user, Language language, boolean createSeparate) throws ApiException {
		em.createQuery("SELECT c.id FROM Company c WHERE c.id = :companyId", Long.class)
				.setParameter("companyId", companyId)
				.setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
				.getResultList();
		Company company = em.find(Company.class, companyId);
		if (company == null || !Objects.equals(companyId, source.getCompanyId())) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid company.");
		}
		if (user.getUserRole() == UserRole.REGIONAL_ADMIN) {
			PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);
		}
		Document document = em.find(Document.class, documentId);
		if (document == null || document.getUploadedBy() == null || !Objects.equals(document.getUploadedBy().getId(), user.getUserId())) {
			throw new ApiException(ApiStatus.UNAUTHORIZED, "You are not authorized to import this document.");
		}
		if (createSeparate) {
			String selectionKey = importSelectionKey(source);
			Long decisions = em.createQuery("SELECT COUNT(d) FROM FarmerImportDecision d WHERE d.company.id = :companyId AND d.document.id = :documentId AND d.selectionKey = :selectionKey", Long.class)
					.setParameter("companyId", companyId).setParameter("documentId", documentId)
					.setParameter("selectionKey", selectionKey).getSingleResult();
			if (decisions > 0) return;
			if (findMatchingUserCustomers(source).isEmpty()) {
				throw new ApiException(ApiStatus.INVALID_REQUEST, "The existing farmer could not be found.");
			}
			addImportedUserCustomer(companyId, source, user, language);
			em.persist(new FarmerImportDecision(company, document, selectionKey));
		} else {
			addPlotsToExistingFarmer(source);
		}
	}

	private String importSelectionKey(ApiUserCustomer farmer) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			String[] fields = {farmer.getFarmerCompanyInternalId(), farmer.getName(), farmer.getSurname(),
					farmer.getLocation().getAddress().getCity()};
			for (String field : fields) {
				byte[] bytes = field == null ? null : field.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
				digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes == null ? -1 : bytes.length).array());
				if (bytes != null) digest.update(bytes);
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is unavailable", e);
		}
	}

	/**
	 * Farmers an imported row is considered a duplicate of: by company-internal ID when the row has
	 * one and it matches, otherwise by name, surname and city. existsUserCustomer and
	 * addPlotsToExistingFarmer must agree on this, or a row reported as a duplicate gets its plots
	 * silently dropped. The comparisons are normalized (case and accents) so MySQL and PostgreSQL
	 * behave identically.
	 */
	private List<UserCustomer> findMatchingUserCustomers(ApiUserCustomer apiUserCustomer) {
		if (StringUtils.isNotBlank(apiUserCustomer.getFarmerCompanyInternalId())) {
			List<UserCustomer> byInternalId = em.createNamedQuery(
							"UserCustomer.getUserCustomerByCompanyAndInternalId",
							UserCustomer.class)
					.setParameter("companyId", apiUserCustomer.getCompanyId())
					.setParameter("internalId", apiUserCustomer.getFarmerCompanyInternalId())
					.getResultList();

			if (!byInternalId.isEmpty()) return byInternalId;
		}

		return em.createNamedQuery("UserCustomer.getUserCustomerByNameSurnameAndCity",
						UserCustomer.class)
				.setParameter("companyId", apiUserCustomer.getCompanyId())
				.setParameter("name", apiUserCustomer.getName())
				.setParameter("surname", apiUserCustomer.getSurname())
				.setParameter("city", apiUserCustomer.getLocation().getAddress().getCity())
				.getResultList();
	}

	public void addPlotsToExistingFarmer(ApiUserCustomer newFarmerData) throws ApiException {
		List<UserCustomer> matches = findMatchingUserCustomers(newFarmerData);
		if (matches.size() != 1) {
			throw new ApiException(ApiStatus.INVALID_REQUEST,
					"Cannot attach plots: the existing farmer could not be identified unambiguously.");
		}
		UserCustomer existingFarmer = matches.get(0);

		for (ApiPlot apiPlot : newFarmerData.getPlots()) {
			if (existingFarmer.getPlots().stream().anyMatch(plot -> sameImportedPlot(plot, apiPlot))) {
				continue;
			}
			Plot plot = new Plot();
			plot.setPlotName(apiPlot.getPlotName());
			if (apiPlot.getCrop() != null && apiPlot.getCrop().getId() != null) {
				plot.setCrop(fetchProductType(apiPlot.getCrop().getId()));
			}
			plot.setNumberOfPlants(apiPlot.getNumberOfPlants());
			plot.setUnit(apiPlot.getUnit());
			plot.setSize(apiPlot.getSize());
			plot.setFarmer(existingFarmer);
			plot.setLastUpdated(new Date());

			for (ApiPlotCoordinate apiPlotCoordinate : apiPlot.getCoordinates()) {
				PlotCoordinate plotCoordinate = new PlotCoordinate();
				plotCoordinate.setLatitude(apiPlotCoordinate.getLatitude());
				plotCoordinate.setLongitude(apiPlotCoordinate.getLongitude());
				plotCoordinate.setPlot(plot);
				plot.getCoordinates().add(plotCoordinate);
			}

			plot.setGeoId(StringUtils.isNotBlank(apiPlot.getGeoId()) ? apiPlot.getGeoId()
					: generatePlotGeoID(plot.getCoordinates()));

			existingFarmer.getPlots().add(plot);
		}
	}

	private boolean sameImportedPlot(Plot existing, ApiPlot imported) {
		if (existing.getCrop() == null || imported.getCrop() == null
				|| !Objects.equals(existing.getCrop().getId(), imported.getCrop().getId())
				|| !Objects.equals(existing.getPlotName(), imported.getPlotName())
				|| !Objects.equals(existing.getSize(), imported.getSize())
				|| !Objects.equals(existing.getUnit(), imported.getUnit())
				|| !Objects.equals(existing.getNumberOfPlants(), imported.getNumberOfPlants())
				|| (StringUtils.isNotBlank(imported.getGeoId()) && !Objects.equals(existing.getGeoId(), imported.getGeoId()))
				|| existing.getCoordinates() == null || imported.getCoordinates() == null) {
			return false;
		}
		List<PlotCoordinate> points = existing.getCoordinates().stream()
				.sorted(Comparator.comparing(PlotCoordinate::getId, Comparator.nullsLast(Comparator.naturalOrder())))
				.toList();
		return sameRing(points, imported.getCoordinates());
	}

	/**
	 * Compares two plot rings independently of where the ring starts and of the direction it is
	 * written in. Two exports of the same field may list the same vertices from a different starting
	 * point (or in the opposite orientation); comparing the lists position by position treated those
	 * as different plots and added the field again on every re-import.
	 */
	private static boolean sameRing(List<PlotCoordinate> persisted, List<ApiPlotCoordinate> imported) {

		List<Double[]> left = openRing(persisted.stream()
				.map(point -> new Double[]{point.getLatitude(), point.getLongitude()})
				.toList());
		List<Double[]> right = openRing(imported.stream()
				.map(point -> new Double[]{point.getLatitude(), point.getLongitude()})
				.toList());

		if (left.size() != right.size() || left.isEmpty()) {
			return false;
		}
		if (left.size() < 3) {
			return matchesRingAt(left, right, 0, false) || matchesRingAt(left, right, 0, true);
		}
		for (int offset = 0; offset < left.size(); offset++) {
			if (matchesRingAt(left, right, offset, false) || matchesRingAt(left, right, offset, true)) {
				return true;
			}
		}
		return false;
	}

	/** Drops a repeated closing vertex so a closed and an open ring compare by the same vertices. */
	private static List<Double[]> openRing(List<Double[]> ring) {
		if (ring.size() > 1 && Objects.equals(ring.get(0)[0], ring.get(ring.size() - 1)[0])
				&& Objects.equals(ring.get(0)[1], ring.get(ring.size() - 1)[1])) {
			return ring.subList(0, ring.size() - 1);
		}
		return ring;
	}

	private static boolean matchesRingAt(List<Double[]> left, List<Double[]> right, int offset, boolean reversed) {

		int size = left.size();
		for (int i = 0; i < size; i++) {
			int j = Math.floorMod(offset + (reversed ? -i : i), size);
			if (!Objects.equals(left.get(i)[0], right.get(j)[0])
					|| !Objects.equals(left.get(i)[1], right.get(j)[1])) {
				return false;
			}
		}
		return true;
	}

	public ApiPaginatedList<ApiUserCustomer> getUserCustomersForCompanyAndType(Long companyId,
	                                                                           UserCustomerType type,
	                                                                           ApiListFarmersRequest request,
	                                                                           CustomUserDetails user,
	                                                                           Language language) throws ApiException {

		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		return PaginationTools.createPaginatedResponse(em, request,
				() -> userCustomerListQueryObject(companyId, type, request),
				uc -> companyApiTools.toApiUserCustomer(uc, user.getUserId(), language));
	}

	public ApiResponse<List<ApiPlot>> getUserCustomersPlotsForCompany(CustomUserDetails authUser,
	                                                                  Long companyId,
	                                                                  Language language) throws ApiException {

		ApiListFarmersRequest request = new ApiListFarmersRequest();
		request.setLimit(10000);

		// First get the user customers of type FARMER
		List<ApiUserCustomer> farmers = getUserCustomersForCompanyAndType(
				companyId,
				UserCustomerType.FARMER,
				request,
				authUser,
				language).items;

		List<ApiPlot> companyFarmersPlots = new ArrayList<>();
		for (ApiUserCustomer farmer: farmers) {
			if (!CollectionUtils.isEmpty(farmer.getPlots())) {
				for (ApiPlot plot: farmer.getPlots()) {

					// Set the farmer ID in the Plot object and add it to the combined collection of plots
					plot.setFarmerId(farmer.getId());
					companyFarmersPlots.add(plot);
				}
			}
		}

		return new ApiResponse<>(companyFarmersPlots);
	}

	public byte[] exportFarmerDataByCompany(CustomUserDetails authUser, Long companyId, Language language) throws IOException, ApiException {

		ApiListFarmersRequest request = new ApiListFarmersRequest();
		request.setLimit(10000);

		org.hibernate.Session session = em.unwrap(org.hibernate.Session.class);
		int previousBatchSize = session.getFetchBatchSize();
		List<ApiUserCustomer> farmers;
		try {
			session.setFetchBatchSize(64);
			farmers = getUserCustomersForCompanyAndType(
					companyId, UserCustomerType.FARMER, request, authUser, language).items;
		} finally {
			session.setFetchBatchSize(previousBatchSize);
		}

		ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
		ZipOutputStream zipOutputStream = new ZipOutputStream(byteArrayOutputStream);

		// Prepare the farmers Excel file and add it to zip
		zipOutputStream.putNextEntry(new ZipEntry("farmers.xlsx"));
		zipOutputStream.write(prepareFarmersExcelFile(farmers, language));
		zipOutputStream.closeEntry();

		// Prepare the Geo-data JSON and add it to zip
		zipOutputStream.putNextEntry(new ZipEntry("geodata.geojson"));
		zipOutputStream.write(prepareFarmersGeoDataFile(farmers));
		zipOutputStream.closeEntry();

		zipOutputStream.close();

		return byteArrayOutputStream.toByteArray();
	}

	private byte[] prepareFarmersExcelFile(List<ApiUserCustomer> apiUserCustomers, Language language) throws IOException {

		ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {

			// Create date cell style
			CellStyle dateCellStyle = workbook.createCellStyle();
			dateCellStyle.setDataFormat((short) 14);

			// Create the Farmers Excel sheet and the Plots Excel sheet
			XSSFSheet farmersSheet = workbook.createSheet(WorkbookUtil.createSafeSheetName(
					TranslateTools.getTranslatedValue(messageSource, "export.farmers.sheet.name", language)));
			XSSFSheet plotsSheet = workbook.createSheet(WorkbookUtil.createSafeSheetName(
					TranslateTools.getTranslatedValue(messageSource, "export.plots.sheet.name", language)));

			// Prepare the headers
			prepareFarmersSheetHeader(farmersSheet, language);
			preparePlotsSheetHeader(plotsSheet, language);

			// For each farmer add the farmer data and the farmer's plots data
			int farmersSheetRowNum = 1;
			int plotsSheetRowNum = 1;
			for (ApiUserCustomer apiUserCustomer : apiUserCustomers) {
				int nextPlotsSheetRowNum = fillFarmersExcelData(
						apiUserCustomer,
						farmersSheet,
						plotsSheet,
						dateCellStyle,
						farmersSheetRowNum,
						plotsSheetRowNum);
				farmersSheetRowNum++;
				if (nextPlotsSheetRowNum > plotsSheetRowNum) {
					plotsSheetRowNum = nextPlotsSheetRowNum;
				}
			}

			workbook.write(byteArrayOutputStream);
		}

		return byteArrayOutputStream.toByteArray();
	}

	private void prepareFarmersSheetHeader(XSSFSheet farmersSheet, Language language) {

		// Prepare the header row for the Farmers sheet
		Row farmersHeaderRow = farmersSheet.createRow(0);
		farmersHeaderRow.createCell(0, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.farmerId.label", language
		));
		farmersHeaderRow.createCell(1, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.companyInternalId.label", language
		));
		farmersHeaderRow.createCell(2, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.lastName.label", language
		));
		farmersHeaderRow.createCell(3, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.firstName.label", language
		));
		farmersHeaderRow.createCell(4, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.village.label", language
		));
		farmersHeaderRow.createCell(5, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.cell.label", language
		));
		farmersHeaderRow.createCell(6, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.sector.label", language
		));
		farmersHeaderRow.createCell(7, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.hondurasFarm.label", language
		));
		farmersHeaderRow.createCell(8, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.hondurasVillage.label", language
		));
		farmersHeaderRow.createCell(9, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.hondurasMunicipality.label", language
		));
		farmersHeaderRow.createCell(10, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.hondurasDepartment.label", language
		));
		farmersHeaderRow.createCell(11, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.streetAddress.label", language
		));
		farmersHeaderRow.createCell(12, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.cityTownVillage.label", language
		));
		farmersHeaderRow.createCell(13, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.stateProvinceRegion.label", language
		));
		farmersHeaderRow.createCell(14, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.zipPostalCode.label", language
		));
		farmersHeaderRow.createCell(15, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.additionalAddress.label", language
		));
		farmersHeaderRow.createCell(16, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.country.label", language
		));
		farmersHeaderRow.createCell(17, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.gender.label", language
		));
		farmersHeaderRow.createCell(18, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.phoneNumber.label", language
		));
		farmersHeaderRow.createCell(19, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.email.label", language
		));
		farmersHeaderRow.createCell(20, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.areaUnit.label", language
		));
		farmersHeaderRow.createCell(21, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.totalCultivatedArea.label", language
		));
		farmersHeaderRow.createCell(22, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.organicProduction.label", language
		));
		farmersHeaderRow.createCell(23, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.areaOrganicCertified.label", language
		));
		farmersHeaderRow.createCell(24, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.startDateOfTransitionToOrganic.label", language
		));
		farmersHeaderRow.createCell(25, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.accountNumber.label", language
		));
		farmersHeaderRow.createCell(26, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.accountHoldersName.label", language
		));
		farmersHeaderRow.createCell(27, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.bankName.label", language
		));
		farmersHeaderRow.createCell(28, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.additionalInformation.label", language
		));
	}

	private void preparePlotsSheetHeader(XSSFSheet plotsSheet, Language language) {

		// Prepare the header row for the Plots sheet
		Row plotsHeaderRow = plotsSheet.createRow(0);
		plotsHeaderRow.createCell(0, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.farmers.column.farmerId.label", language
		));
		plotsHeaderRow.createCell(1, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.plotId.label", language
		));
		plotsHeaderRow.createCell(2, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.plotName.label", language
		));
		plotsHeaderRow.createCell(3, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.crop.label", language
		));
		plotsHeaderRow.createCell(4, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.numberOfPlants.label", language
		));
		plotsHeaderRow.createCell(5, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.unit.label", language
		));
		plotsHeaderRow.createCell(6, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.size.label", language
		));
		plotsHeaderRow.createCell(7, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.geoId.label", language
		));
		plotsHeaderRow.createCell(8, CellType.STRING).setCellValue(TranslateTools.getTranslatedValue(
				messageSource, "export.plots.column.dateOfTransitionToOrganic.label", language
		));
	}

	private int fillFarmersExcelData(ApiUserCustomer apiUserCustomer,
	                                 XSSFSheet farmersSheet,
	                                 XSSFSheet plotsSheet,
	                                 CellStyle dateCellStyle,
	                                 int farmersSheetRowNum,
	                                 int plotsSheetRowNum) {

		Row farmerRow = farmersSheet.createRow(farmersSheetRowNum);

		// Create farmer ID column
		farmerRow.createCell(0, CellType.STRING).setCellValue(apiUserCustomer.getId());
		// farmersSheet.autoSizeColumn(0);

		// Create company internal ID column
		farmerRow.createCell(1, CellType.STRING).setCellValue(apiUserCustomer.getFarmerCompanyInternalId());
		// farmersSheet.autoSizeColumn(1);

		// Create last name column
		farmerRow.createCell(2, CellType.STRING).setCellValue(apiUserCustomer.getSurname());
		// farmersSheet.autoSizeColumn(2);

		// Create first name column
		farmerRow.createCell(3, CellType.STRING).setCellValue(apiUserCustomer.getName());
		// farmersSheet.autoSizeColumn(3);

		// The API accepts a farmer without an address, without a country or without a gender: one such
		// record must not make the whole company's export fail, so missing values become empty cells.
		ApiAddress address = apiUserCustomer.getLocation() != null && apiUserCustomer.getLocation().getAddress() != null
				? apiUserCustomer.getLocation().getAddress()
				: new ApiAddress();

		// Create village column
		farmerRow.createCell(4, CellType.STRING).setCellValue(address.getVillage());
		// farmersSheet.autoSizeColumn(4);

		// Create cell column
		farmerRow.createCell(5, CellType.STRING).setCellValue(address.getCell());
		// farmersSheet.autoSizeColumn(5);

		// Create sector column
		farmerRow.createCell(6, CellType.STRING).setCellValue(address.getSector());
		// farmersSheet.autoSizeColumn(6);

		// Create Honduras farm column
		farmerRow.createCell(7, CellType.STRING).setCellValue(address.getHondurasFarm());
		// farmersSheet.autoSizeColumn(7);

		// Create Honduras village column
		farmerRow.createCell(8, CellType.STRING).setCellValue(address.getHondurasVillage());
		// farmersSheet.autoSizeColumn(8);

		// Create Honduras municipality column
		farmerRow.createCell(9, CellType.STRING).setCellValue(address.getHondurasMunicipality());
		// farmersSheet.autoSizeColumn(9);

		// Create Honduras department column
		farmerRow.createCell(10, CellType.STRING).setCellValue(address.getHondurasDepartment());
		// farmersSheet.autoSizeColumn(10);

		// Create street address column
		farmerRow.createCell(11, CellType.STRING).setCellValue(address.getAddress());
		// farmersSheet.autoSizeColumn(11);

		// Create city/town/village column
		farmerRow.createCell(12, CellType.STRING).setCellValue(address.getCity());
		// farmersSheet.autoSizeColumn(12);

		// Create state/province/region column
		farmerRow.createCell(13, CellType.STRING).setCellValue(address.getState());
		// farmersSheet.autoSizeColumn(13);

		// Create ZIP/postal code column
		farmerRow.createCell(14, CellType.STRING).setCellValue(address.getZip());
		// farmersSheet.autoSizeColumn(14);

		// Create additional address column
		farmerRow.createCell(15, CellType.STRING).setCellValue(address.getOtherAddress());
		// farmersSheet.autoSizeColumn(15);

		// Create country column
		farmerRow.createCell(16, CellType.STRING).setCellValue(address.getCountry() != null ? address.getCountry().getName() : null);
		// farmersSheet.autoSizeColumn(16);

		// Create gender column
		farmerRow.createCell(17, CellType.STRING).setCellValue(apiUserCustomer.getGender() != null
				? TranslateTools.getTranslatedValue(messageSource, "export.farmers.column.gender.value." + apiUserCustomer.getGender(), Language.EN)
				: null);
		// farmersSheet.autoSizeColumn(17);

		// Create phone number column
		farmerRow.createCell(18, CellType.STRING).setCellValue(apiUserCustomer.getPhone());
		// farmersSheet.autoSizeColumn(18);

		// Create email column
		farmerRow.createCell(19, CellType.STRING).setCellValue(apiUserCustomer.getEmail());
		// farmersSheet.autoSizeColumn(19);

		// Create area unit column
		farmerRow.createCell(20, CellType.STRING);

		// Create total cultivated area column
		farmerRow.createCell(21, CellType.NUMERIC);

		// Create organic production column
		farmerRow.createCell(22, CellType.STRING);

		// Create area organic certified
		farmerRow.createCell(23, CellType.NUMERIC);

		// Create start date of transition to organic column
		farmerRow.createCell(24, CellType.NUMERIC);
		farmerRow.getCell(24).setCellStyle(dateCellStyle);

		// If farm info is present set column values for farm info columns
		if (apiUserCustomer.getFarm() != null) {

			farmerRow.getCell(20).setCellValue(apiUserCustomer.getFarm().getAreaUnit());
			// farmersSheet.autoSizeColumn(20);

			if (apiUserCustomer.getFarm().getTotalCultivatedArea() != null) {
				farmerRow.getCell(21).setCellValue(apiUserCustomer.getFarm().getTotalCultivatedArea().doubleValue());
				// farmersSheet.autoSizeColumn(21);
			}

			farmerRow.getCell(22).setCellValue(BooleanUtils.isTrue(apiUserCustomer.getFarm().getOrganic()) ? "Y" : "N");
			// farmersSheet.autoSizeColumn(22);

			if (apiUserCustomer.getFarm().getAreaOrganicCertified() != null) {
				farmerRow.getCell(23).setCellValue(apiUserCustomer.getFarm().getAreaOrganicCertified().doubleValue());
				// farmersSheet.autoSizeColumn(23);
			}

			farmerRow.getCell(24).setCellValue(apiUserCustomer.getFarm().getStartTransitionToOrganic());
			// farmersSheet.autoSizeColumn(24);
		}

		// Create account number column
		farmerRow.createCell(25, CellType.STRING);

		// Create account holder's column
		farmerRow.createCell(26, CellType.STRING);

		// Create bank name column
		farmerRow.createCell(27, CellType.STRING);

		// Create additional information column
		farmerRow.createCell(28, CellType.STRING);

		// If bank information is present set values for bank info columns
		if (apiUserCustomer.getBank() != null) {

			farmerRow.getCell(25).setCellValue(apiUserCustomer.getBank().getAccountNumber());
			// farmersSheet.autoSizeColumn(25);

			farmerRow.getCell(26).setCellValue(apiUserCustomer.getBank().getAccountHolderName());
			// farmersSheet.autoSizeColumn(26);

			farmerRow.getCell(27).setCellValue(apiUserCustomer.getBank().getBankName());
			// farmersSheet.autoSizeColumn(27);

			farmerRow.getCell(28).setCellValue(apiUserCustomer.getBank().getAdditionalInformation());
			// farmersSheet.autoSizeColumn(28);
		}

		// Fill farmer's plots data
		for (ApiPlot apiPlot : apiUserCustomer.getPlots()) {

			Row plotRow = plotsSheet.createRow(plotsSheetRowNum++);

			// Create farmer ID column (used to connect the farmer data from the Farmers sheet and the plot data in the Plots sheet)
			plotRow.createCell(0, CellType.STRING).setCellValue(apiUserCustomer.getId());
			// plotsSheet.autoSizeColumn(0);

			// Create plot ID column
			plotRow.createCell(1, CellType.STRING).setCellValue(apiPlot.getId());
			// plotsSheet.autoSizeColumn(1);

			// Create plot name column
			plotRow.createCell(2, CellType.STRING).setCellValue(apiPlot.getPlotName());
			// plotsSheet.autoSizeColumn(2);

			// Create plot crop column
			plotRow.createCell(3, CellType.STRING);
			if (apiPlot.getCrop() != null) {
				plotRow.getCell(3).setCellValue(apiPlot.getCrop().getName());
				// plotsSheet.autoSizeColumn(3);
			}

			// Create number of plants column
			plotRow.createCell(4, CellType.NUMERIC);
			if (apiPlot.getNumberOfPlants() != null) {
				plotRow.getCell(4).setCellValue(apiPlot.getNumberOfPlants());
				// plotsSheet.autoSizeColumn(4);
			}

			// Create unit column
			plotRow.createCell(5, CellType.STRING).setCellValue(apiPlot.getUnit());
			// plotsSheet.autoSizeColumn(5);

			// Create size column
			plotRow.createCell(6, CellType.NUMERIC);
			if (apiPlot.getSize() != null) {
				plotRow.getCell(6).setCellValue(apiPlot.getSize());
				// plotsSheet.autoSizeColumn(6);
			}

			// Create Geo-ID column
			plotRow.createCell(7, CellType.STRING).setCellValue(apiPlot.getGeoId());
			// plotsSheet.autoSizeColumn(7);

			// Create date of transition to organic
			plotRow.createCell(8, CellType.NUMERIC).setCellValue(apiPlot.getOrganicStartOfTransition());
			plotRow.getCell(8).setCellStyle(dateCellStyle);
			// plotsSheet.autoSizeColumn(8);
		}

		return plotsSheetRowNum;
	}

	private byte[] prepareFarmersGeoDataFile(List<ApiUserCustomer> apiUserCustomers) throws ApiException {

		// Create the list for holding features that will be included in the feature collection
		List<Feature> features = new ArrayList<>();

		// For every farmer create Point or Polygon features
		for (ApiUserCustomer apiUserCustomer : apiUserCustomers) {
			for (ApiPlot apiPlot : apiUserCustomer.getPlots()) {

				// Plots created without drawing the boundary have no coordinates and cannot be
				// represented as GeoJSON; skip them instead of failing the whole export.
				List<ApiPlotCoordinate> coordinates = apiPlot.getCoordinates();
				if (coordinates == null || coordinates.isEmpty()) {
					continue;
				}

				Feature feature;

				// If less than 3 coordinates we have single Point geometry
				if (coordinates.size() < 3) {

					Point point = Point.fromLngLat(
							coordinates.get(0).getLongitude(),
							coordinates.get(0).getLatitude()
					);
					feature = Feature.fromGeometry(point);
				} else {

					List<Point> polygonCoordinates = coordinates
							.stream()
							.map(apiPlotCoordinate -> Point.fromLngLat(
									apiPlotCoordinate.getLongitude(), apiPlotCoordinate.getLatitude()
							))
							.collect(Collectors.toList());

					// Polygon feature requires that first and last coordinate pair is the same
					ApiPlotCoordinate firstCoordinatePair = coordinates.get(0);
					polygonCoordinates.add(
							Point.fromLngLat(firstCoordinatePair.getLongitude(), firstCoordinatePair.getLatitude()));

					Polygon polygon = Polygon.fromLngLats(List.of(polygonCoordinates));
					feature = Feature.fromGeometry(polygon);
				}

				feature.addNumberProperty("farmerID", apiUserCustomer.getId());
				feature.addNumberProperty("plotID", apiPlot.getId());
				feature.addStringProperty("geoID", Optional.ofNullable(apiPlot.getGeoId()).orElse(""));

				features.add(feature);
			}
		}

		return FeatureCollection.fromFeatures(features).toJson().getBytes();
	}

	/**
	 * A farmer or collector may have no address at all, but an address always names its country:
	 * the response mappers and the farmer export read it. Without this check such a request failed
	 * later, while mapping the response, with an internal error (HTTP 500).
	 */
	private static void requireCountryInAddress(ApiUserCustomer apiUserCustomer) throws ApiException {
		ApiUserCustomerLocation location = apiUserCustomer.getLocation();
		if (location == null || location.getAddress() == null) {
			return;
		}
		ApiCountry country = location.getAddress().getCountry();
		if (country == null || country.getId() == null) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "The address needs a country");
		}
	}

	@Transactional
	public ApiUserCustomer addUserCustomer(Long companyId, ApiUserCustomer apiUserCustomer, CustomUserDetails user, Language language) throws ApiException {
		return addUserCustomer(companyId, apiUserCustomer, user, language, null);
	}

	@Transactional
	public ApiUserCustomer addUserCustomer(Long companyId, ApiUserCustomer apiUserCustomer, CustomUserDetails user, Language language,
										   String clientRequestId) throws ApiException {
		return addUserCustomer(companyId, apiUserCustomer, user, language, false, clientRequestId);
	}

	@Transactional
	public ApiUserCustomer addImportedUserCustomer(Long companyId, ApiUserCustomer apiUserCustomer, CustomUserDetails user, Language language) throws ApiException {
		return addUserCustomer(companyId, apiUserCustomer, user, language, true, null);
	}

	private ApiUserCustomer addUserCustomer(Long companyId, ApiUserCustomer apiUserCustomer, CustomUserDetails user, Language language,
											boolean imported, String clientRequestId) throws ApiException {

		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		String idempotencyKey = normalizeClientRequestId(clientRequestId);
		if (idempotencyKey != null) {
			UserCustomer existing = findUserCustomerByClientRequestId(companyId, idempotencyKey);
			if (existing != null) {
				return companyApiTools.toApiUserCustomer(existing, user.getUserId(), language);
			}
		}

		requireCountryInAddress(apiUserCustomer);
		validatePlotCoordinates(apiUserCustomer.getPlots());

		UserCustomer userCustomer = new UserCustomer();
		userCustomer.setCompany(company);
		userCustomer.setClientRequestId(idempotencyKey);
		userCustomer.setFarmerCompanyInternalId(apiUserCustomer.getFarmerCompanyInternalId());
		userCustomer.setGender(apiUserCustomer.getGender());
		userCustomer.setType(apiUserCustomer.getType());
		userCustomer.setEmail(apiUserCustomer.getEmail());
		userCustomer.setName(apiUserCustomer.getName());
		userCustomer.setSurname(apiUserCustomer.getSurname());
		userCustomer.setPhone(apiUserCustomer.getPhone());
		userCustomer.setHasSmartphone(apiUserCustomer.getHasSmartphone());

		if (apiUserCustomer.getBank() != null) {
			userCustomer.setBank(new BankInformation());
			userCustomer.getBank().setAccountHolderName(apiUserCustomer.getBank().getAccountHolderName());
			userCustomer.getBank().setAccountNumber(apiUserCustomer.getBank().getAccountNumber());
			userCustomer.getBank().setAdditionalInformation(apiUserCustomer.getBank().getAdditionalInformation());
			userCustomer.getBank().setBankName(apiUserCustomer.getBank().getBankName());
		}

		if (apiUserCustomer.getFarm() != null) {
			userCustomer.setFarm(new FarmInformation());
			userCustomer.getFarm().setAreaUnit(apiUserCustomer.getFarm().getAreaUnit());
			userCustomer.getFarm().setAreaOrganicCertified(apiUserCustomer.getFarm().getAreaOrganicCertified());
			userCustomer.getFarm().setOrganic(apiUserCustomer.getFarm().getOrganic());
			userCustomer.getFarm().setStartTransitionToOrganic(apiUserCustomer.getFarm().getStartTransitionToOrganic());
			userCustomer.getFarm().setTotalCultivatedArea(apiUserCustomer.getFarm().getTotalCultivatedArea());
		}

		UserCustomerLocation userCustomerLocation = new UserCustomerLocation();
		if (apiUserCustomer.getLocation() != null) {
			userCustomerLocation.setLatitude(roundCoordinate(apiUserCustomer.getLocation().getLatitude()));
			userCustomerLocation.setLongitude(roundCoordinate(apiUserCustomer.getLocation().getLongitude()));
			userCustomerLocation.setPubliclyVisible(apiUserCustomer.getLocation().getPubliclyVisible());
			if (apiUserCustomer.getLocation().getAddress() != null) {
				userCustomerLocation.setAddress(new Address());
				userCustomerLocation.getAddress().setAddress(apiUserCustomer.getLocation().getAddress().getAddress());
				userCustomerLocation.getAddress().setCell(apiUserCustomer.getLocation().getAddress().getCell());
				userCustomerLocation.getAddress().setCity(apiUserCustomer.getLocation().getAddress().getCity());
				userCustomerLocation.getAddress().setCountry(getCountry(apiUserCustomer.getLocation().getAddress().getCountry().getId()));
				userCustomerLocation.getAddress().setSector(apiUserCustomer.getLocation().getAddress().getSector());
				userCustomerLocation.getAddress().setState(apiUserCustomer.getLocation().getAddress().getState());
				userCustomerLocation.getAddress().setVillage(apiUserCustomer.getLocation().getAddress().getVillage());
				userCustomerLocation.getAddress().setOtherAddress(apiUserCustomer.getLocation().getAddress().getOtherAddress());
				userCustomerLocation.getAddress().setZip(apiUserCustomer.getLocation().getAddress().getZip());
				userCustomerLocation.getAddress().setHondurasDepartment(apiUserCustomer.getLocation().getAddress().getHondurasDepartment());
				userCustomerLocation.getAddress().setHondurasFarm(apiUserCustomer.getLocation().getAddress().getHondurasFarm());
				userCustomerLocation.getAddress().setHondurasMunicipality(apiUserCustomer.getLocation().getAddress().getHondurasMunicipality());
				userCustomerLocation.getAddress().setHondurasVillage(apiUserCustomer.getLocation().getAddress().getHondurasVillage());
			}
		}
		em.persist(userCustomerLocation);

		userCustomer.setUserCustomerLocation(userCustomerLocation);
		em.persist(userCustomer);

		// Set product types
		if (apiUserCustomer.getProductTypes() != null) {
			for(ApiProductType apiProductType: apiUserCustomer.getProductTypes()){
				UserCustomerProductType userCustomerProductType = new UserCustomerProductType();
				userCustomerProductType.setProductType(fetchProductType(apiProductType.getId()));
				userCustomerProductType.setUserCustomer(userCustomer);
				em.persist(userCustomerProductType);
			}
		}

		// Set farm plants information
		if (apiUserCustomer.getFarm() != null && !apiUserCustomer.getFarm().getFarmPlantInformationList().isEmpty()) {
			userCustomer.setFarmPlantInformationList(new HashSet<>());

			for(ApiFarmPlantInformation apiPlantInfo: apiUserCustomer.getFarm().getFarmPlantInformationList()) {
				FarmPlantInformation farmPlantInformation = new FarmPlantInformation();
				farmPlantInformation.setNumberOfPlants(apiPlantInfo.getNumberOfPlants());
				farmPlantInformation.setPlantCultivatedArea(apiPlantInfo.getPlantCultivatedArea());
				farmPlantInformation.setProductType(fetchProductType(apiPlantInfo.getProductType().getId()));
				farmPlantInformation.setUserCustomer(userCustomer);

				userCustomer.getFarmPlantInformationList().add(farmPlantInformation);
			}
		}

		// Add the company as default cooperative
		userCustomer.setCooperatives(new HashSet<>());
		UserCustomerCooperative userCustomerCooperative = new UserCustomerCooperative();
		userCustomerCooperative.setCompany(company);
		userCustomerCooperative.setRole(apiUserCustomer.getType());
		userCustomerCooperative.setUserCustomer(userCustomer);
		userCustomer.getCooperatives().add(userCustomerCooperative);
		em.persist(userCustomerCooperative);

		// Set associations
		userCustomer.setAssociations(new HashSet<>());
		if (apiUserCustomer.getAssociations() != null) {
			for (ApiUserCustomerAssociation apiUserCustomerAssociation : apiUserCustomer.getAssociations()) {
				UserCustomerAssociation userCustomerAssociation = new UserCustomerAssociation();
				userCustomerAssociation.setCompany(em.find(Company.class, apiUserCustomerAssociation.getCompany().getId()));
				userCustomerAssociation.setUserCustomer(userCustomer);
				userCustomer.getAssociations().add(userCustomerAssociation);
				em.persist(userCustomerAssociation);
			}
		}

		// Set certifications
		if (!CollectionUtils.isEmpty(apiUserCustomer.getCertifications())) {
			for (ApiCertification apiCertification : apiUserCustomer.getCertifications()) {
				UserCustomerCertification certification = new UserCustomerCertification();
				certification.setUserCustomer(userCustomer);
				certification.setDescription(apiCertification.getDescription());
				certification.setType(apiCertification.getType());
				certification.setValidity(apiCertification.getValidity());
				certification.setCertificate(commonService.fetchDocument(user.getUserId(), apiCertification.getCertificate()));
				userCustomer.getCertifications().add(certification);
			}
		}

		// If user customer is of type add plots
		if (apiUserCustomer.getType().equals(UserCustomerType.FARMER) && !CollectionUtils.isEmpty(apiUserCustomer.getPlots())) {
			for (ApiPlot apiPlot : apiUserCustomer.getPlots()) {
				Plot plot = new Plot();
				plot.setPlotName(apiPlot.getPlotName());
				plot.setCrop(fetchProductType(apiPlot.getCrop().getId()));
				plot.setNumberOfPlants(apiPlot.getNumberOfPlants());
				plot.setUnit(apiPlot.getUnit());
				plot.setSize(apiPlot.getSize());
				plot.setOrganicStartOfTransition(apiPlot.getOrganicStartOfTransition());
				plot.setFarmer(userCustomer);
				plot.setLastUpdated(new Date());

				for (ApiPlotCoordinate apiPlotCoordinate : apiPlot.getCoordinates()) {
					PlotCoordinate plotCoordinate = new PlotCoordinate();
					plotCoordinate.setLatitude(imported
							? apiPlotCoordinate.getLatitude() : roundCoordinate(apiPlotCoordinate.getLatitude()));
					plotCoordinate.setLongitude(imported
							? apiPlotCoordinate.getLongitude() : roundCoordinate(apiPlotCoordinate.getLongitude()));
					plotCoordinate.setPlot(plot);
					plot.getCoordinates().add(plotCoordinate);

				}

				plot.setGeoId(imported && StringUtils.isNotBlank(apiPlot.getGeoId()) ? apiPlot.getGeoId()
						: generatePlotGeoID(plot.getCoordinates()));

				userCustomer.getPlots().add(plot);
			}
		}

		if (idempotencyKey != null) {
			// Force the unique (company, client request id) check inside the service call, so a
			// concurrent retry throws here and the controller can read the winning row.
			em.flush();
		}

		return companyApiTools.toApiUserCustomer(userCustomer, user.getUserId(), language);
	}

	/**
	 * Loads the farmer a retried request refers to. The caller is the controller fallback for a
	 * concurrent duplicate-key insert, so this runs in its own transaction after the failed one
	 * was rolled back.
	 */
	@Transactional
	public ApiUserCustomer getUserCustomerByClientRequestId(Long companyId, String clientRequestId,
														   CustomUserDetails user, Language language) throws ApiException {

		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		UserCustomer existing = findUserCustomerByClientRequestId(companyId, normalizeClientRequestId(clientRequestId));
		return existing == null ? null : companyApiTools.toApiUserCustomer(existing, user.getUserId(), language);
	}

	private UserCustomer findUserCustomerByClientRequestId(Long companyId, String clientRequestId) {
		if (StringUtils.isBlank(clientRequestId)) {
			return null;
		}

		List<UserCustomer> matches = em.createNamedQuery(
						"UserCustomer.getUserCustomerByCompanyAndClientRequestId", UserCustomer.class)
				.setParameter("companyId", companyId)
				.setParameter("clientRequestId", clientRequestId)
				.setMaxResults(1)
				.getResultList();

		return matches.isEmpty() ? null : matches.get(0);
	}

	/**
	 * Empty keys are treated as absent so older clients keep their previous behaviour. The
	 * database column is 64 characters wide, and a longer key is a client error instead of a
	 * database error later in the request.
	 */
	private String normalizeClientRequestId(String clientRequestId) throws ApiException {
		if (clientRequestId == null) {
			return null;
		}

		String key = clientRequestId.trim();
		if (key.isEmpty()) {
			return null;
		}
		if (key.length() > 64) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Idempotency-Key must be at most 64 characters");
		}

		return key;
	}

	@Transactional
	public ApiUserCustomer updateUserCustomer(ApiUserCustomer apiUserCustomer, CustomUserDetails user, Language language) throws ApiException {

		if (apiUserCustomer == null) {
			return null;
		}

		UserCustomer userCustomer = fetchUserCustomer(apiUserCustomer.getId());
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);
		requireCountryInAddress(apiUserCustomer);
		validatePlotCoordinates(apiUserCustomer.getPlots());

		userCustomer.setName(apiUserCustomer.getName());
		userCustomer.setSurname(apiUserCustomer.getSurname());
		userCustomer.setEmail(apiUserCustomer.getEmail());
		userCustomer.setFarmerCompanyInternalId(apiUserCustomer.getFarmerCompanyInternalId());
		userCustomer.setPhone(apiUserCustomer.getPhone());
		userCustomer.setHasSmartphone(apiUserCustomer.getHasSmartphone());
		userCustomer.setGender(apiUserCustomer.getGender());
		userCustomer.setType(apiUserCustomer.getType());

		if (userCustomer.getBank() == null) {
			userCustomer.setBank(new BankInformation());
		}
		userCustomer.getBank().setAccountHolderName(apiUserCustomer.getBank().getAccountHolderName());
		userCustomer.getBank().setAccountNumber(apiUserCustomer.getBank().getAccountNumber());
		userCustomer.getBank().setAdditionalInformation(apiUserCustomer.getBank().getAdditionalInformation());
		userCustomer.getBank().setBankName(apiUserCustomer.getBank().getBankName());

		if (userCustomer.getFarm() == null) {
			userCustomer.setFarm(new FarmInformation());
		}
		userCustomer.getFarm().setAreaUnit(apiUserCustomer.getFarm().getAreaUnit());
		userCustomer.getFarm().setAreaOrganicCertified(apiUserCustomer.getFarm().getAreaOrganicCertified());
		userCustomer.getFarm().setOrganic(apiUserCustomer.getFarm().getOrganic());
		userCustomer.getFarm().setStartTransitionToOrganic(apiUserCustomer.getFarm().getStartTransitionToOrganic());
		userCustomer.getFarm().setTotalCultivatedArea(apiUserCustomer.getFarm().getTotalCultivatedArea());

		if (userCustomer.getUserCustomerLocation() == null) {
			UserCustomerLocation location = new UserCustomerLocation();
			em.persist(location);
			userCustomer.setUserCustomerLocation(location);
		} else {
			Long references = em.createQuery(
						"SELECT COUNT(uc) FROM UserCustomer uc WHERE uc.userCustomerLocation.id = :locationId",
						Long.class)
					.setParameter("locationId", userCustomer.getUserCustomerLocation().getId())
					.getSingleResult();
			if (references > 1) {
				// Keep changes to this farmer/collector from changing another record.
				UserCustomerLocation location = new UserCustomerLocation();
				em.persist(location);
				userCustomer.setUserCustomerLocation(location);
			}
		}
		if (userCustomer.getUserCustomerLocation().getAddress() == null) {
			userCustomer.getUserCustomerLocation().setAddress(new Address());
		}

		// Set generic address fields
		userCustomer.getUserCustomerLocation().getAddress().setAddress(apiUserCustomer.getLocation().getAddress().getAddress());
		userCustomer.getUserCustomerLocation().getAddress().setCity(apiUserCustomer.getLocation().getAddress().getCity());
		userCustomer.getUserCustomerLocation().getAddress().setState(apiUserCustomer.getLocation().getAddress().getState());
		userCustomer.getUserCustomerLocation().getAddress().setOtherAddress(apiUserCustomer.getLocation().getAddress().getOtherAddress());

		// Set Rwanda specific address fields
		userCustomer.getUserCustomerLocation().getAddress().setVillage(apiUserCustomer.getLocation().getAddress().getVillage());
		userCustomer.getUserCustomerLocation().getAddress().setCell(apiUserCustomer.getLocation().getAddress().getCell());
		userCustomer.getUserCustomerLocation().getAddress().setSector(apiUserCustomer.getLocation().getAddress().getSector());

		// Set Honduras specific address fields
		userCustomer.getUserCustomerLocation().getAddress().setHondurasDepartment(apiUserCustomer.getLocation().getAddress().getHondurasDepartment());
		userCustomer.getUserCustomerLocation().getAddress().setHondurasFarm(apiUserCustomer.getLocation().getAddress().getHondurasFarm());
		userCustomer.getUserCustomerLocation().getAddress().setHondurasMunicipality(apiUserCustomer.getLocation().getAddress().getHondurasMunicipality());
		userCustomer.getUserCustomerLocation().getAddress().setHondurasVillage(apiUserCustomer.getLocation().getAddress().getHondurasVillage());

		// Set the address country
		Country country = getCountry(apiUserCustomer.getLocation().getAddress().getCountry().getId());
		userCustomer.getUserCustomerLocation().getAddress().setCountry(country);

		userCustomer.getUserCustomerLocation().setLatitude(roundCoordinate(apiUserCustomer.getLocation().getLatitude()));
		userCustomer.getUserCustomerLocation().setLongitude(roundCoordinate(apiUserCustomer.getLocation().getLongitude()));
		userCustomer.getUserCustomerLocation().setPubliclyVisible(apiUserCustomer.getLocation().getPubliclyVisible());

		// Set product types
		if (apiUserCustomer.getProductTypes() != null) {
			updateUserCustomerProductTypes(apiUserCustomer, userCustomer);
		}

		// Update farm plant information
		if (apiUserCustomer.getFarm() != null && !apiUserCustomer.getFarm().getFarmPlantInformationList().isEmpty()) {
			updateUserCustomerPlantInformation(apiUserCustomer, userCustomer);
		}

		if (userCustomer.getAssociations() == null) {
			userCustomer.setAssociations(new HashSet<>());
		}

		// Update user customer associations
		userCustomer.getAssociations().removeIf(userCustomerAssociation -> apiUserCustomer.getAssociations().stream().noneMatch(apiUserCustomerAssociation -> userCustomerAssociation.getId().equals(apiUserCustomerAssociation.getId())));
		for (ApiUserCustomerAssociation apiUserCustomerAssociation : apiUserCustomer.getAssociations()) {
			if (userCustomer.getAssociations().stream().noneMatch(userCustomerAssociation -> userCustomerAssociation.getId().equals(apiUserCustomerAssociation.getId()))) {
				UserCustomerAssociation userCustomerAssociation = new UserCustomerAssociation();
				userCustomerAssociation.setCompany(em.find(Company.class, apiUserCustomerAssociation.getCompany().getId()));
				userCustomerAssociation.setUserCustomer(userCustomer);
				userCustomer.getAssociations().add(userCustomerAssociation);
				em.persist(userCustomerAssociation);
			}
		}

		if (userCustomer.getCooperatives() == null) {
			userCustomer.setCooperatives(new HashSet<>());
		}

		// Update user customer cooperatives
		userCustomer.getCooperatives().removeIf(userCustomerCooperative -> apiUserCustomer.getCooperatives().stream().noneMatch(apiUserCustomerCooperative -> userCustomerCooperative.getId().equals(apiUserCustomerCooperative.getId())));
		for (ApiUserCustomerCooperative apiUserCustomerCooperative : apiUserCustomer.getCooperatives()) {
			if (userCustomer.getCooperatives().stream().noneMatch(userCustomerCooperative -> userCustomerCooperative.getId().equals(apiUserCustomerCooperative.getId()))) {
				UserCustomerCooperative userCustomerCooperative = new UserCustomerCooperative();
				userCustomerCooperative.setUserCustomer(userCustomer);
				userCustomerCooperative.setCompany(em.find(Company.class, apiUserCustomerCooperative.getCompany().getId()));
				userCustomerCooperative.setRole(apiUserCustomerCooperative.getUserCustomerType());
				userCustomer.getCooperatives().add(userCustomerCooperative);
				em.persist(userCustomerCooperative);
			}
		}

		userCustomer.getPlots().removeIf(
				plot -> apiUserCustomer.getPlots().stream().noneMatch(apiPlot -> plot.getId().equals(apiPlot.getId())));

		for (ApiPlot apiPlot: apiUserCustomer.getPlots()) {

			Plot plot = userCustomer.getPlots().stream()
					.filter(p -> p.getId() !=  null && p.getId().equals(apiPlot.getId())).findFirst()
					.orElse(new Plot());

			List<List<Double>> previousBoundary = boundaryOf(plot);

			plot.getCoordinates().removeIf(coordinate -> apiPlot.getCoordinates().stream()
					.noneMatch(apiCoordinate -> coordinate.getId().equals(apiCoordinate.getId())));

			for (ApiPlotCoordinate apiPlotCoordinate : apiPlot.getCoordinates()) {
				PlotCoordinate plotCoordinate = plot.getCoordinates().stream()
						.filter(p -> p.getId() != null && p.getId()
								.equals(apiPlotCoordinate.getId()))
						.findFirst()
						.orElse(new PlotCoordinate());

				plotCoordinate.setLatitude(roundCoordinate(apiPlotCoordinate.getLatitude()));
				plotCoordinate.setLongitude(roundCoordinate(apiPlotCoordinate.getLongitude()));

				if (plotCoordinate.getId() == null) {
					plotCoordinate.setPlot(plot);
					plot.getCoordinates().add(plotCoordinate);
				}
			}

			plot.setPlotName(apiPlot.getPlotName());
			plot.setNumberOfPlants(apiPlot.getNumberOfPlants());
			plot.setSize(apiPlot.getSize());
			plot.setLastUpdated(new Date());
			plot.setOrganicStartOfTransition(apiPlot.getOrganicStartOfTransition());
			plot.setUnit(apiPlot.getUnit());

			if (plot.getId() != null) {
				// A GeoID names a boundary: once the boundary changes, the stored one points to other land.
				if (!previousBoundary.equals(boundaryOf(plot))) {
					plot.setGeoId(null);
				}
				refreshGeoIDForUserCustomerPlot(userCustomer.getId(), plot.getId(), user, language);
			} else {
				plot.setGeoId(generatePlotGeoID(plot.getCoordinates()));
			}

			if (apiPlot.getCrop() != null) {
				plot.setCrop(fetchProductType(apiPlot.getCrop().getId()));
			}

			if (plot.getId() == null) {
				plot.setFarmer(userCustomer);
				userCustomer.getPlots().add(plot);
			}
		}

		// Update user customer certifications
		userCustomer.getCertifications().removeIf(ucc -> apiUserCustomer.getCertifications().stream().noneMatch(apiUCC -> ucc.getId().equals(apiUCC.getId())));
		for (ApiCertification apiCertification : apiUserCustomer.getCertifications()) {

			UserCustomerCertification certification;
			if (apiCertification.getId() == null) {
				certification = new UserCustomerCertification();
				certification.setUserCustomer(userCustomer);
				userCustomer.getCertifications().add(certification);
			} else {
				certification = userCustomer.getCertifications().stream()
						.filter(ucc -> ucc.getId().equals(apiCertification.getId())).findAny().orElseThrow();
			}

			certification.setCertificate(commonService.fetchDocument(user.getUserId(), apiCertification.getCertificate()));
			certification.setType(apiCertification.getType());
			certification.setDescription(apiCertification.getDescription());
			certification.setValidity(apiCertification.getValidity());
		}

		return companyApiTools.toApiUserCustomer(userCustomer, user.getUserId(), language);
	}

	private void updateUserCustomerProductTypes(ApiUserCustomer apiUserCustomer, UserCustomer userCustomer) throws ApiException {

		userCustomer.getProductTypes().clear();

		for (ApiProductType apiProductType : apiUserCustomer.getProductTypes()) {
			UserCustomerProductType userCustomerProductType = new UserCustomerProductType();
			userCustomerProductType.setProductType(fetchProductType(apiProductType.getId()));
			userCustomerProductType.setUserCustomer(userCustomer);

			userCustomer.getProductTypes().add(userCustomerProductType);
		}
	}

	private void updateUserCustomerPlantInformation(ApiUserCustomer apiUserCustomer, UserCustomer userCustomer) throws ApiException {

		// remove all old data
		userCustomer.getFarmPlantInformationList().clear();

		// add new
		for (ApiFarmPlantInformation apiPlantInfo: apiUserCustomer.getFarm().getFarmPlantInformationList()) {
			FarmPlantInformation farmPlantInformation = new FarmPlantInformation();
			farmPlantInformation.setNumberOfPlants(apiPlantInfo.getNumberOfPlants());
			farmPlantInformation.setPlantCultivatedArea(apiPlantInfo.getPlantCultivatedArea());
			farmPlantInformation.setProductType(fetchProductType(apiPlantInfo.getProductType().getId()));
			farmPlantInformation.setUserCustomer(userCustomer);

			userCustomer.getFarmPlantInformationList().add(farmPlantInformation);
		}
	}

	public byte[] exportUserCustomerGeoData(CustomUserDetails authUser, Long id) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), authUser);

		// Mapbox's JSON adapter rounds coordinates; preserve the stored doubles in the export.
		ObjectNode collection = JsonNodeFactory.instance.objectNode();
		collection.put("type", "FeatureCollection");
		ArrayNode features = collection.putArray("features");

		for (Plot plot : userCustomer.getPlots()) {

			ObjectNode feature = features.addObject();
			feature.put("type", "Feature");
			ObjectNode geometry = feature.putObject("geometry");
			if (plot.getCoordinates().size() < 3) {
				geometry.put("type", "Point");
				ArrayNode point = geometry.putArray("coordinates");
				point.add(plot.getCoordinates().get(0).getLongitude());
				point.add(plot.getCoordinates().get(0).getLatitude());
			} else {
				geometry.put("type", "Polygon");
				ArrayNode ring = geometry.putArray("coordinates").addArray();
				for (PlotCoordinate coordinate : plot.getCoordinates()) {
					ArrayNode point = ring.addArray();
					point.add(coordinate.getLongitude());
					point.add(coordinate.getLatitude());
				}
				PlotCoordinate first = plot.getCoordinates().get(0);
				PlotCoordinate last = plot.getCoordinates().get(plot.getCoordinates().size() - 1);
				if (!Objects.equals(first.getLatitude(), last.getLatitude())
						|| !Objects.equals(first.getLongitude(), last.getLongitude())) {
					ArrayNode point = ring.addArray();
					point.add(first.getLongitude());
					point.add(first.getLatitude());
				}
			}
			feature.putObject("properties").put("geoID", Optional.ofNullable(plot.getGeoId()).orElse(""));
		}

		return collection.toString().getBytes(StandardCharsets.UTF_8);
	}

	@Transactional
	public void uploadUserCustomerGeoData(CustomUserDetails authUser, Long id, MultipartFile file) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), authUser);

		FeatureCollection featureCollection;
		try {
			featureCollection = FeatureCollection.fromJson(new String(file.getBytes()));
		} catch (IOException e) {
			SafeExceptionLog.error(logger, "Error while reading GeoJSON file", e);
			throw new ApiException(ApiStatus.ERROR, "Error while reading GeoJSON file");
		} catch (RuntimeException e) {
			logger.warn("Invalid GeoJSON file uploaded");
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid GeoJSON file");
		}

		if (featureCollection == null) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid GeoJSON file");
		}
		if (!CollectionUtils.isEmpty(featureCollection.features())) {
			List<Feature> features = featureCollection.features();
			boolean hasPlottableGeometry = features.stream()
					.anyMatch(feature -> feature != null
							&& (feature.geometry() instanceof Polygon || feature.geometry() instanceof Point));
			ProductType productType = hasPlottableGeometry ? requireProductType(userCustomer) : null;

			List<ApiPlot> plots = new ArrayList<>();
			int plotIndex = 1;
			int pointIndex = 1;
			for (Feature feature : features) {
				if (feature == null) {
					throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid GeoJSON feature");
				}
				if (feature.geometry() instanceof Polygon) {

					Polygon polygon = (Polygon) feature.geometry();
					if (polygon.coordinates() != null && polygon.coordinates().size() > 1) {
						throw new ApiException(ApiStatus.INVALID_REQUEST, "GeoJSON polygons with holes are not supported");
					}
					if (polygon.coordinates() == null || polygon.coordinates().isEmpty()
							|| polygon.coordinates().get(0) == null || polygon.coordinates().get(0).size() < 4
							|| polygon.coordinates().get(0).stream().anyMatch(java.util.Objects::isNull)
							|| !polygon.coordinates().get(0).get(0).equals(
									polygon.coordinates().get(0).get(polygon.coordinates().get(0).size() - 1))) {
						throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid GeoJSON polygon ring");
					}

					List<Point> polygonCoordinates = polygon.coordinates().get(0);
					for (Point coordinate : polygonCoordinates) {
						validateGeoJsonCoordinate(coordinate.latitude(), coordinate.longitude());
					}

					ApiPlot apiPlot = new ApiPlot();
					apiPlot.setPlotName("Plot " + plotIndex++);

					double polygonSizeInHa = TurfMeasurement.area(feature) / SQUARE_METRES_PER_HECTARE;
					apiPlot.setSize(Math.floor(polygonSizeInHa * 100) / 100);
					apiPlot.setUnit("ha");

					apiPlot.setCoordinates(polygonCoordinates.stream().map(lngLat -> {
						ApiPlotCoordinate coordinate = new ApiPlotCoordinate();
						coordinate.setLongitude(lngLat.longitude());
						coordinate.setLatitude(lngLat.latitude());
						return coordinate;
					}).collect(Collectors.toList()));

					apiPlot.setCrop(apiProductType(productType));
					plots.add(apiPlot);

				} else if (feature.geometry() instanceof Point) {

					Point point = (Point) feature.geometry();
					validateGeoJsonCoordinate(point.latitude(), point.longitude());

					ApiPlot apiPlot = new ApiPlot();
					apiPlot.setPlotName("Point " + pointIndex++);

					ApiPlotCoordinate coordinate = new ApiPlotCoordinate();
					coordinate.setLongitude(point.longitude());
					coordinate.setLatitude(point.latitude());
					apiPlot.setCoordinates(List.of(coordinate));

					apiPlot.setCrop(apiProductType(productType));
					plots.add(apiPlot);
				}
			}

			for (ApiPlot apiPlot : plots) {
				createUserCustomerPlot(id, authUser, Language.EN, apiPlot);
			}
		}
	}

	private void validateGeoJsonCoordinate(double latitude, double longitude) throws ApiException {
		try {
			GeoCoordinateValidator.validate(latitude, longitude);
		} catch (IllegalArgumentException e) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid GeoJSON coordinates: " + e.getMessage());
		}
	}

	/**
	 * Rejects out-of-range plot coordinates before the caller mutates the farmer or calls an
	 * external service. Empty coordinate lists stay allowed: an incomplete plot is a valid
	 * registration and existing records may not have a boundary yet.
	 */
	private void validatePlotCoordinates(List<ApiPlot> plots) throws ApiException {
		if (plots == null) {
			return;
		}
		for (ApiPlot plot : plots) {
			if (plot == null || plot.getCoordinates() == null) {
				continue;
			}
			for (ApiPlotCoordinate coordinate : plot.getCoordinates()) {
				if (coordinate == null || coordinate.getLatitude() == null || coordinate.getLongitude() == null) {
					throw new ApiException(ApiStatus.INVALID_REQUEST,
							"Plot coordinates must contain latitude and longitude");
				}
				try {
					GeoCoordinateValidator.validate(coordinate.getLatitude(), coordinate.getLongitude());
				} catch (IllegalArgumentException e) {
					throw new ApiException(ApiStatus.INVALID_REQUEST,
							"Invalid plot coordinates: " + e.getMessage());
				}
			}
		}
	}

	private ApiProductType apiProductType(ProductType productType) {
		ApiProductType apiProductType = new ApiProductType();
		apiProductType.setId(productType.getId());
		return apiProductType;
	}

	private ProductType requireProductType(UserCustomer userCustomer) throws ApiException {
		return userCustomer.getProductTypes().stream()
				.map(UserCustomerProductType::getProductType)
				.filter(Objects::nonNull)
				.findFirst()
				.orElseThrow(() -> new ApiException(ApiStatus.INVALID_REQUEST,
						"The farmer has no product type. Add one before uploading geo-data."));
	}

	@Transactional
	public void deleteUserCustomer(Long id, CustomUserDetails user) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);

		em.remove(userCustomer);
	}

	@Transactional
	public ApiPlot createUserCustomerPlot(Long userCustomerId,
										  CustomUserDetails user,
										  Language language,
										  ApiPlot request) throws ApiException {

		return createUserCustomerPlot(userCustomerId, user, language, request, null);
	}

	@Transactional
	public ApiPlot createUserCustomerPlot(Long userCustomerId,
										  CustomUserDetails user,
										  Language language,
										  ApiPlot request,
										  String clientRequestId) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(userCustomerId);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);

		String idempotencyKey = normalizeClientRequestId(clientRequestId);
		if (idempotencyKey != null) {
			Plot existing = findPlotByClientRequestId(userCustomerId, idempotencyKey);
			if (existing != null) {
				return PlotMapper.toApiPlot(existing, language);
			}
		}

		validatePlotCoordinates(List.of(request));

		Plot plot = new Plot();
		plot.setClientRequestId(idempotencyKey);
		plot.setPlotName(request.getPlotName());
		plot.setCrop(fetchProductType(request.getCrop().getId()));
		plot.setNumberOfPlants(request.getNumberOfPlants());
		plot.setUnit(request.getUnit());
		plot.setSize(request.getSize());
		plot.setOrganicStartOfTransition(request.getOrganicStartOfTransition());
		plot.setFarmer(userCustomer);
		plot.setLastUpdated(new Date());

		for (ApiPlotCoordinate apiPlotCoordinate : request.getCoordinates()) {
			PlotCoordinate plotCoordinate = new PlotCoordinate();
			plotCoordinate.setLatitude(roundCoordinate(apiPlotCoordinate.getLatitude()));
			plotCoordinate.setLongitude(roundCoordinate(apiPlotCoordinate.getLongitude()));
			plotCoordinate.setPlot(plot);
			plot.getCoordinates().add(plotCoordinate);
		}

		// Generate Plot GeoID
		plot.setGeoId(generatePlotGeoID(plot.getCoordinates()));

		em.persist(plot);

		if (idempotencyKey != null) {
			// Force the unique (farmer, client request id) check inside the service call.
			em.flush();
		}

		return PlotMapper.toApiPlot(plot, language);
	}

	/**
	 * Loads the plot a retried request refers to. Used by the controller after a concurrent
	 * duplicate-key insert rolled the creating transaction back.
	 */
	@Transactional
	public ApiPlot getUserCustomerPlotByClientRequestId(Long userCustomerId, String clientRequestId,
														CustomUserDetails user, Language language) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(userCustomerId);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);

		Plot existing = findPlotByClientRequestId(userCustomerId, normalizeClientRequestId(clientRequestId));
		return existing == null ? null : PlotMapper.toApiPlot(existing, language);
	}

	private Plot findPlotByClientRequestId(Long farmerId, String clientRequestId) {
		if (StringUtils.isBlank(clientRequestId)) {
			return null;
		}

		List<Plot> matches = em.createNamedQuery(
						"Plot.getPlotByFarmerAndClientRequestId", Plot.class)
				.setParameter("farmerId", farmerId)
				.setParameter("clientRequestId", clientRequestId)
				.setMaxResults(1)
				.getResultList();

		return matches.isEmpty() ? null : matches.get(0);
	}

	@Transactional
	public ApiPlot refreshGeoIDForUserCustomerPlot(Long userCustomerId,
												   Long plotId,
												   CustomUserDetails user,
												   Language language) throws ApiException {

		UserCustomer userCustomer = fetchUserCustomer(userCustomerId);
		PermissionsUtil.checkUserIfCompanyEnrolled(userCustomer.getCompany().getUsers().stream().toList(), user);

		Plot plot = userCustomer.getPlots()
				.stream()
				.filter(p -> p.getId().equals(plotId))
				.findAny()
				.orElseThrow(() -> new ApiException(ApiStatus.INVALID_REQUEST, "Invalid Plot ID"));

		if (StringUtils.isBlank(plot.getGeoId())) {
			plot.setGeoId(generatePlotGeoID(plot.getCoordinates()));
		}

		return PlotMapper.toApiPlot(plot, language);
	}

	/**
	 * The corners of a plot, to tell whether an edit changed its boundary. They are rounded like the
	 * edited ones, so that saving an imported plot unchanged keeps its GeoID, and a repeated closing
	 * corner is ignored.
	 */
	private static List<List<Double>> boundaryOf(Plot plot) {
		List<List<Double>> corners = new ArrayList<>();
		for (PlotCoordinate coordinate : plot.getCoordinates()) {
			corners.add(Arrays.asList(roundCoordinate(coordinate.getLatitude()), roundCoordinate(coordinate.getLongitude())));
		}
		if (corners.size() > 1 && corners.get(0).equals(corners.get(corners.size() - 1))) {
			corners.remove(corners.size() - 1);
		}
		return corners;
	}

	/**
	 * Rounds a coordinate entered through the plot API to {@link #COORDINATE_DECIMAL_PLACES} decimal
	 * places. Imported coordinates deliberately do not pass through this method: they are persisted
	 * exactly as read, so that a GeoID shipped with the file keeps matching its boundary.
	 *
	 * @param value coordinate to round, may be null
	 * @return the rounded value, or null if the input was null
	 */
	private static Double roundCoordinate(Double value) {
		if (value == null) {
			return null;
		}
		return BigDecimal.valueOf(value).setScale(COORDINATE_DECIMAL_PLACES, RoundingMode.HALF_UP).doubleValue();
	}

	private String generatePlotGeoID(List<PlotCoordinate> coordinatesSet) {

		List<PlotCoordinate> coordinates = new ArrayList<>(coordinatesSet);

		if (coordinates.isEmpty() || coordinates.size() < 3) {
			return null;
		}

		try {
			fixCoordinatesForApiCall(coordinates);

			ApiRegisterFieldBoundaryResponse response = agStackClientService.registerFieldBoundaryResponse(coordinates);
			if (!CollectionUtils.isEmpty(response.getMatchedGeoIDs())) {
                // On errors API returns additional message
                if (response.getMessage() != null) {
                    logger.warn("AgStack reported a matched plot boundary");
                }
				return response.getMatchedGeoIDs().stream().findFirst().orElse(null);
			} else {
                // On errors API returns additional message
                if (response.getGeoID() == null && response.getMessage() != null) {
                    logger.warn("AgStack did not return a plot GeoID");
                }
				return response.getGeoID();
			}

		} catch (Exception e) {
			SafeExceptionLog.error(logger, "Error while generating plot geoid", e);
		}

		return null;
	}

	/**
	 * If first coordinate is not equal to last, add first coordinate to list, becouse of the geo API
	 * @param coordinates - coordinates list
	 */
	private void fixCoordinatesForApiCall(List<PlotCoordinate> coordinates) {
		if (coordinates != null && !coordinates.isEmpty() && coordinates.size() > 2) {
			int lastIndex = coordinates.size() - 1;
			if (coordinates.get(0).getLatitude() != null && coordinates.get(lastIndex).getLatitude() != null &&
					coordinates.get(0).getLongitude() != null && coordinates.get(lastIndex).getLongitude() != null) {
				if (!coordinates.get(0).getLatitude().equals(coordinates.get(lastIndex).getLatitude()) ||
						!coordinates.get(0).getLongitude().equals(coordinates.get(lastIndex).getLongitude())
				) {
					// if coordinates not equal, add first as last
					coordinates.add(coordinates.get(0));
				}
			}
		}
	}

	public ApiPaginatedList<ApiCompanyCustomer> listCompanyCustomers(CustomUserDetails authUser, Long companyId, ApiListCustomersRequest request) throws ApiException {

		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), authUser);

		return PaginationTools.createPaginatedResponse(em, request, () -> customerListQueryObject(companyId, request),
				CompanyCustomerMapper::toApiCompanyCustomer);
	}

	private TorpedoProjector<ProductCompany, ApiCompanyListResponse> associationsCompanyListQueryObject(Long companyId) {

		ProductCompany productCompanyCompany = Torpedo.from(ProductCompany.class);
		OnGoingLogicalCondition companyCondition = Torpedo.condition(productCompanyCompany.getCompany().getId()).eq(companyId);
		Torpedo.where(companyCondition);
		List<Long> associatedProductIds = Torpedo.select(productCompanyCompany.getProduct().getId()).list(em);

		ProductCompany productCompanyProduct = Torpedo.from(ProductCompany.class);
		OnGoingLogicalCondition productCondition = Torpedo.condition()
				.and(productCompanyProduct.getProduct().getId()).in(associatedProductIds)
				.and(productCompanyProduct.getType()).eq(ProductCompanyType.ASSOCIATION);
		Torpedo.where(productCondition);

		return new TorpedoProjector<>(productCompanyProduct, ApiCompanyListResponse.class)
				.add(productCompanyProduct.getCompany().getId(), ApiCompanyListResponse::setId)
				.add(productCompanyProduct.getCompany().getName(), ApiCompanyListResponse::setName)
				.add(productCompanyProduct.getCompany().getStatus(), ApiCompanyListResponse::setStatus);
	}

	public ApiPaginatedList<ApiCompanyListResponse> getAssociations(Long id, ApiPaginatedRequest request, CustomUserDetails user) throws ApiException {

		Company company = companyQueries.fetchCompany(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		return PaginationTools.createPaginatedResponse(em, request, () -> associationsCompanyListQueryObject(id));
	}

	private Function<Company> connectedCompanyListQueryObject(Long companyId) {

		ProductCompany productsProxy = Torpedo.from(ProductCompany.class);
		OnGoingLogicalCondition companyCondition = Torpedo.condition(productsProxy.getCompany().getId()).eq(companyId);
		Torpedo.where(companyCondition);
		List<Long> associatedProductIds = Torpedo.select(productsProxy.getProduct().getId()).list(em);

		ProductCompany companiesProxy = Torpedo.from(ProductCompany.class);
		OnGoingLogicalCondition condition = Torpedo.condition();

		condition = condition.and(companiesProxy.getProduct().getId()).in(associatedProductIds);
		condition = condition.and(companiesProxy.getCompany().getId()).neq(companyId);

		Torpedo.where(condition);

		return Torpedo.distinct(companiesProxy.getCompany());
	}

	public ApiPaginatedList<ApiCompanyListResponse> getConnectedCompanies(Long id, ApiPaginatedRequest request, CustomUserDetails user) throws ApiException {

		Company company = companyQueries.fetchCompany(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		return PaginationTools.createPaginatedResponse1(em, request, () -> connectedCompanyListQueryObject(id),
				CompanyApiTools::toApiCompanyListResponse);
	}

	private CompanyCustomer customerListQueryObject(Long companyId, ApiListCustomersRequest request) {
		CompanyCustomer companyCustomer = Torpedo.from(CompanyCustomer.class);

		OnGoingLogicalCondition condition = Torpedo.condition();

		condition = condition.and(companyCustomer.getCompany().getId()).eq(companyId);

		if (request.getQuery() != null) {
			condition = condition.and(SearchTools.normalized(companyCustomer.getName())).like().any(SearchTools.normalize(request.getQuery()));
		}

		Torpedo.where(condition);

		switch (request.sortBy) {
			case "name": QueryTools.orderBy(request.sort, companyCustomer.getName()); break;
			case "contact": QueryTools.orderBy(request.sort, companyCustomer.getContact()); break;
			case "email": QueryTools.orderBy(request.sort, companyCustomer.getEmail()); break;
		}

		return companyCustomer;
	}

	public ApiCompanyCustomer getCompanyCustomer(Long companyCustomerId, CustomUserDetails user) throws ApiException {

		CompanyCustomer companyCustomer = fetchCompanyCustomer(companyCustomerId);
		PermissionsUtil.checkUserIfCompanyEnrolled(companyCustomer.getCompany().getUsers().stream().toList(), user);

		return CompanyCustomerMapper.toApiCompanyCustomer(companyCustomer);
	}

	public CompanyCustomer fetchCompanyCustomer(Long id) throws ApiException {
		CompanyCustomer companyCustomer = em.find(CompanyCustomer.class, id);
		if (companyCustomer == null) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid Company customer ID");
		}

		return companyCustomer;
	}

	private UserCustomer fetchUserCustomer(Long id) throws ApiException {
		UserCustomer userCustomer = em.find(UserCustomer.class, id);
		if (userCustomer == null) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid Company user customer ID");
		}

		return userCustomer;
	}

	private ProductType fetchProductType(Long id) throws ApiException {

		ProductType productType = em.find(ProductType.class, id);
		if (productType == null) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid product type ID");
		}

		return productType;
	}

	@Transactional
	public ApiCompanyCustomer createCompanyCustomer(ApiCompanyCustomer apiCompanyCustomer, CustomUserDetails user) throws ApiException {

		Company company = em.find(Company.class, apiCompanyCustomer.getCompanyId());
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), user);

		CompanyCustomer companyCustomer = new CompanyCustomer();
		companyCustomer.setCompany(company);
		companyCustomer.setContact(apiCompanyCustomer.getContact());
		companyCustomer.setEmail(apiCompanyCustomer.getEmail());
		companyCustomer.setLocation(new GeoAddress());
		companyApiTools.updateLocation(companyCustomer.getLocation(), apiCompanyCustomer.getLocation());
		companyCustomer.setName(apiCompanyCustomer.getName());
		companyCustomer.setOfficialCompanyName(apiCompanyCustomer.getOfficialCompanyName());
		companyCustomer.setPhone(apiCompanyCustomer.getPhone());
		companyCustomer.setVatId(apiCompanyCustomer.getVatId());

		em.persist(companyCustomer);
		return CompanyCustomerMapper.toApiCompanyCustomer(companyCustomer);
	}

	@Transactional
	public ApiCompanyCustomer updateCompanyCustomer(ApiCompanyCustomer apiCompanyCustomer, CustomUserDetails user) throws ApiException {

		if (apiCompanyCustomer == null) {
			return null;
		}

		CompanyCustomer companyCustomer = fetchCompanyCustomer(apiCompanyCustomer.getId());
		PermissionsUtil.checkUserIfCompanyEnrolled(companyCustomer.getCompany().getUsers().stream().toList(), user);

		companyCustomer.setContact(apiCompanyCustomer.getContact());
		companyCustomer.setEmail(apiCompanyCustomer.getEmail());
		if (companyCustomer.getLocation() == null) {
			companyCustomer.setLocation(new GeoAddress());
		}
		companyApiTools.updateLocation(companyCustomer.getLocation(), apiCompanyCustomer.getLocation());
		companyCustomer.setName(apiCompanyCustomer.getName());
		companyCustomer.setOfficialCompanyName(apiCompanyCustomer.getOfficialCompanyName());
		companyCustomer.setPhone(apiCompanyCustomer.getPhone());
		companyCustomer.setVatId(apiCompanyCustomer.getVatId());

		return CompanyCustomerMapper.toApiCompanyCustomer(companyCustomer);
	}

	@Transactional
	public void deleteCompanyCustomer(Long id, CustomUserDetails user) throws ApiException {

		CompanyCustomer companyCustomer = fetchCompanyCustomer(id);
		PermissionsUtil.checkUserIfCompanyEnrolled(companyCustomer.getCompany().getUsers().stream().toList(), user);

		// Product orders and stock orders keep a reference to their customer; removing it would only
		// fail on the foreign key with a generic error.
		Long productOrders = em.createQuery(
						"SELECT COUNT(po) FROM ProductOrder po WHERE po.customer.id = :customerId", Long.class)
				.setParameter("customerId", id)
				.getSingleResult();
		Long stockOrders = em.createQuery(
						"SELECT COUNT(so) FROM StockOrder so WHERE so.consumerCompanyCustomer.id = :customerId", Long.class)
				.setParameter("customerId", id)
				.getSingleResult();
		if (productOrders > 0 || stockOrders > 0) {
			throw new ApiException(ApiStatus.VALIDATION_ERROR, "Cannot delete a company customer that has orders");
		}

		em.remove(companyCustomer);
	}

	private void mergeToCompany(Company c, Long otherCompanyId) throws ApiException {
		Company other = companyQueries.fetchCompany(otherCompanyId);
		if (other.getStatus() != CompanyStatus.ACTIVE) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Merging to non-active company is impossible");
		}

		Set<Long> otherUsers = other.getUsers().stream().map(cu -> cu.getUser().getId()).collect(Collectors.toSet());
		for (CompanyUser cu : c.getUsers()) {
			if (!otherUsers.contains(cu.getUser().getId())) {
				CompanyUser otherCu = new CompanyUser();
				otherCu.setUser(cu.getUser());
				otherCu.setCompany(other);
				other.getUsers().add(otherCu);
			}
		}
		c.setStatus(CompanyStatus.DEACTIVATED);
	}

	private void removeUserFromCompany(Long userId, Company c) {
		c.getUsers().removeIf(cu -> cu.getUser().getId().equals(userId));
	}

	private void addUserToCompany(Long userId, Company c, CompanyUserRole cur) throws ApiException {
		if (c.getUsers().stream().anyMatch(cu -> cu.getUser().getId().equals(userId))) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "User already exists");
		}
		User user = userQueries.fetchUser(userId);
		CompanyUser cu = new CompanyUser();
		cu.setUser(user);
		cu.setCompany(c);
		cu.setRole(cur);
		c.getUsers().add(cu);
	}

	private void setUserCompanyRole(Long userId, Company c, CompanyUserRole cur) throws ApiException {
		Optional<CompanyUser> optCu = c.getUsers().stream().filter(cu -> cu.getUser().getId().equals(userId)).findAny();
		if (optCu.isEmpty()) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "User does not exist or does not exist on the company");
		}
		optCu.get().setRole(cur);
	}

	private void activateCompany(Company company) throws ApiException {
		if (company.getStatus() == CompanyStatus.ACTIVE) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid status");
		}
		company.setStatus(CompanyStatus.ACTIVE);
		userQueries.activateUsersForCompany(company.getId());
	}

	private void deactivateCompany(Company company) throws ApiException {
		if (company.getStatus() == CompanyStatus.DEACTIVATED) {
			throw new ApiException(ApiStatus.INVALID_REQUEST, "Invalid status");
		}
		company.setStatus(CompanyStatus.DEACTIVATED);
	}

	private UserCustomer userCustomerListQueryObject(Long companyId, UserCustomerType type, ApiListFarmersRequest request) {
		UserCustomer userCustomer = Torpedo.from(UserCustomer.class);

		OnGoingLogicalCondition condition = Torpedo.condition();

		condition = condition.and(userCustomer.getCompany().getId()).eq(companyId);
		condition = condition.and(userCustomer.getType()).eq(type);

		if (request.getQuery() != null && !request.getQuery().isEmpty()) {
			OnGoingLogicalCondition queryCondition = Torpedo.condition();
			switch (request.getSearchBy() == null ? "" : request.getSearchBy()) {
				case "BY_NAME":
					queryCondition = Torpedo.condition(SearchTools.normalized(userCustomer.getName())).like().any(SearchTools.normalize(request.getQuery()));
					break;
				case "BY_SURNAME":
					queryCondition = Torpedo.condition(SearchTools.normalized(userCustomer.getSurname())).like().any(SearchTools.normalize(request.getQuery()));
					break;
				default:
					// BY_NAME_AND_SURNAME, and also a query sent without searchBy (or with an unknown
					// value): switching on a null String threw a NullPointerException (500).
					queryCondition = Torpedo.condition(SearchTools.normalized(userCustomer.getName())).like().any(SearchTools.normalize(request.getQuery()))
							.or(Torpedo.condition(SearchTools.normalized(userCustomer.getSurname())).like().any(SearchTools.normalize(request.getQuery())));
					break;
			}
			condition = condition.and(queryCondition);
		}

		Torpedo.where(condition);

		switch (request.getSortBy()) {
			case "BY_ID":
				QueryTools.orderBy(request.getSort(), userCustomer.getId());
				break;
			case "BY_NAME":
				QueryTools.orderBy(request.getSort(), userCustomer.getName());
				break;
			case "BY_SURNAME":
				QueryTools.orderBy(request.getSort(), userCustomer.getSurname());
				break;
		}

		return userCustomer;
	}

	private Country getCountry(Long id) {
		return em.find(Country.class, id);
	}

	public boolean isSystemAdmin(CustomUserDetails customUserDetails) {
		return UserRole.SYSTEM_ADMIN.equals(customUserDetails.getUserRole());
	}

	public boolean isCompanyAdmin(CustomUserDetails customUserDetails, Long companyId) {
		CompanyUser companyUser = Torpedo.from(CompanyUser.class);
		Torpedo.where(companyUser.getCompany().getId()).eq(companyId).
				and(companyUser.getUser().getId()).eq(customUserDetails.getUserId()).
				and(companyUser.getRole()).eq(CompanyUserRole.COMPANY_ADMIN);
		List<CompanyUser> companyUserList = Torpedo.select(companyUser).list(em);
		return !companyUserList.isEmpty();
	}

	public ApiPaginatedList<ApiValueChain> getCompanyValueChainList(Long companyId, ApiPaginatedRequest request, CustomUserDetails authUser) throws ApiException {

		// user permissions check
		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), authUser);

		return PaginationTools.createPaginatedResponse(em, request, () -> getCompanyValueChains(companyId, request),
				ValueChainMapper::toApiValueChainBase);
	}

	public ValueChain getCompanyValueChains(Long companyId, ApiPaginatedRequest request) {

		CompanyValueChain companyValueChainProxy = Torpedo.from(CompanyValueChain.class);
		OnGoingLogicalCondition companyCondition = Torpedo.condition(companyValueChainProxy.getCompany().getId()).eq(companyId);
		Torpedo.where(companyCondition);
		List<Long> valueChainIds = Torpedo.select(companyValueChainProxy.getValueChain().getId()).list(em);

		ValueChain valueChainProxy = Torpedo.from(ValueChain.class);
		OnGoingLogicalCondition valueChainCondition = Torpedo.condition().and(valueChainProxy.getId()).in(valueChainIds);
		Torpedo.where(valueChainCondition);

		switch (request.sortBy) {
			case "name":
				QueryTools.orderBy(request.sort, valueChainProxy.getName());
				break;
			case "description":
				QueryTools.orderBy(request.sort, valueChainProxy.getDescription());
				break;
			default:
				QueryTools.orderBy(request.sort, valueChainProxy.getId());
		}

		return valueChainProxy;
	}

	public ApiPaginatedList<ApiProductType> getCompanyProductTypesList(Long companyId, ApiPaginatedRequest request, CustomUserDetails authUser, Language language) throws ApiException {

		// user permissions check
		Company company = companyQueries.fetchCompany(companyId);
		PermissionsUtil.checkUserIfCompanyEnrolled(company.getUsers().stream().toList(), authUser);

		return PaginationTools.createPaginatedResponse(em, request, () -> getCompanyProductTypes(companyId, request),
				apt -> ProductTypeMapper.toApiProductType(apt, language));
	}

	public ProductType getCompanyProductTypes(Long companyId, ApiPaginatedRequest request) {

		CompanyValueChain companyValueChainProxy = Torpedo.from(CompanyValueChain.class);
		OnGoingLogicalCondition companyCondition = Torpedo.condition(companyValueChainProxy.getCompany().getId()).eq(companyId);
		Torpedo.where(companyCondition);
		List<Long> productTypeIds = Torpedo.select(companyValueChainProxy.getValueChain().getProductType().getId()).list(em);

		if (productTypeIds != null) {
			// calc distinct ids
			productTypeIds = productTypeIds.stream().distinct().collect(Collectors.toList());
		}

		ProductType productTypeProxy = Torpedo.from(ProductType.class);
		OnGoingLogicalCondition productTypeCondition = Torpedo.condition().and(productTypeProxy.getId()).in(productTypeIds);
		Torpedo.where(productTypeCondition);

		if (request != null) {
			switch (request.sortBy) {
				case "name":
					QueryTools.orderBy(request.sort, productTypeProxy.getName());
					break;
				case "description":
					QueryTools.orderBy(request.sort, productTypeProxy.getDescription());
					break;
				default:
					QueryTools.orderBy(request.sort, productTypeProxy.getId());
			}
		}

		return productTypeProxy;
	}

}
