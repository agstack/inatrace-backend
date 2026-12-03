# Existing suites — route-level baseline for #34

This table covers the 45 registered operations in `UserController` and
`CompanyController` at commit `018a7f8`. It cites representative HTTP test
methods from the merged suites. **Partial** means at least one relevant HTTP
case exists; it does not claim that all positive, denied, anonymous, leakage,
and persisted-state scenarios required by #34 are present. **Gap** means no
HTTP case was identified in the merged suites inspected here. The five
`AuthenticationTokenValidityTest` cases exercise token validity without
calling an API route, so they complement this table but cannot fill an HTTP
operation row. This first pass found **29 partial routes and 16 gaps** among
the 45 operations; it does not change the parent issue's acceptance criteria.
Rows are updated as later PRs close gaps, so the table shows the current
evidence while the counts above describe that first pass only. **Verified**
means the row has success, foreign-tenant, anonymous and leakage/persisted-
state checks as applicable.

The main issue describes these areas as covered because suites exist. This
audit does not silently mark an entire controller covered on that basis.
Before closing #34, each partial row needs its missing scenarios identified
and each gap needs a test or an explicit policy-based exception. The campaign
owner can schedule those additions in a separate #34 follow-up PR so the five
sub-issue PRs remain focused.

| Method | Registered route | Handler | Area | Existing HTTP evidence | Status |
|---|---|---|---|---|---|
| `DELETE` | `/api/company/companyCustomers/{id}` | `CompanyController#deleteCompanyCustomer` | Companies | `CompanyCustomerDeletionTest`: success, foreign tenant 403, anonymous 401; the customer remains on refusal | Verified |
| `DELETE` | `/api/company/userCustomers/{id}` | `CompanyController#deleteUserCustomer` | Farmers/plots | FarmerAndPlotApiTest#deleteFarmerSuccessRemovesIt; #foreignFarmerCannotBeDeleted; #farmerWritesRefuseAnonymousCallers | Verified |
| `GET` | `/api/company/admin/list` | `CompanyController#listCompaniesAdmin` | Companies | CompanyApiTest#adminListShowsAllCompaniesToSystemAdmin; #adminListRefusesPlainUser; #companyReadEndpointsRefuseAnonymousCallers | Partial |
| `GET` | `/api/company/associations/{id}` | `CompanyController#getAssociations` | Companies | `CompanyApiTest#getAssociationsListsAssociatedCompanies`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/companyCustomers/list/{companyId}` | `CompanyController#getCompanyCustomersList` | Companies | `CompanyApiTest#listCompanyCustomersReturnsThem`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/companyCustomers/{id}` | `CompanyController#getCompanyCustomer` | Companies | `CompanyApiTest#getCompanyCustomerReturnsIt`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/list` | `CompanyController#listCompanies` | Companies | CompanyApiTest#listReturnsOnlyOwnCompanies; #companyReadEndpointsRefuseAnonymousCallers | Partial |
| `GET` | `/api/company/profile/{id}` | `CompanyController#getCompany` | Companies | CompanyApiTest#getCompanyRefusesUnrelatedUser; #getCompanyAllowsEnrolledUser; #companyReadEndpointsRefuseAnonymousCallers | Partial |
| `GET` | `/api/company/profile/{id}/name` | `CompanyController#getCompanyName` | Companies | CompanyApiTest#getCompanyNameRefusesUnrelatedUser; #getCompanyNameAllowsEnrolledUser; #companyReadEndpointsRefuseAnonymousCallers | Partial |
| `GET` | `/api/company/profile/{id}/onboardingState` | `CompanyController#getCompanyOnboardingState` | Companies | `CompanyApiTest#onboardingStateReportsEmptyCompany`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/profile/{id}/users` | `CompanyController#getCompanyUsers` | Companies | CompanyApiTest#getCompanyUsersRefusesUnrelatedUser; #getCompanyUsersListsEnrolledUsers; #companyReadEndpointsRefuseAnonymousCallers | Partial |
| `GET` | `/api/company/userCustomers/{companyId}/exportFarmerData` | `CompanyController#exportFarmerDataByCompany` | Farmers/plots | FarmerAndPlotApiTest#ownCompanyFarmerExportIsDownloadable; #foreignCompanyFarmerExportIsRejected; #anonymousCallersAreRefused | Verified |
| `GET` | `/api/company/userCustomers/{companyId}/plots` | `CompanyController#getUserCustomersPlotsForCompany` | Farmers/plots | FarmerAndPlotApiTest#ownCompanyPlotsAreReadable; #foreignCompanyPlotsAreRejected; #anonymousCallersAreRefused | Verified |
| `GET` | `/api/company/userCustomers/{companyId}/{type}` | `CompanyController#getUserCustomersForCompanyAndType` | Farmers/plots | FarmerAndPlotApiTest#ownCompanyFarmerListIsReadable; #foreignCompanyFarmerListIsRejected; #anonymousCallersAreRefused | Verified |
| `GET` | `/api/company/userCustomers/{id}` | `CompanyController#getUserCustomer` | Farmers/plots | FarmerAndPlotApiTest#ownFarmerIsReadable; #foreignFarmerByIdIsRejected; #anonymousCallersAreRefused | Verified |
| `GET` | `/api/company/userCustomers/{id}/exportGeoData` | `CompanyController#exportUserCustomerGeoData` | Farmers/plots | FarmerAndPlotApiTest#ownFarmerGeoDataIsExportable; #foreignFarmerGeoDataExportIsRejected; #anonymousCallersAreRefused | Verified |
| `GET` | `/api/company/{id}/connected-companies` | `CompanyController#getConnectedCompanies` | Companies | `CompanyApiTest#getConnectedCompaniesListsPartners`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/{id}/product-types` | `CompanyController#getCompanyProductTypes` | Companies | `CompanyApiTest#getCompanyProductTypesListsThem`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/company/{id}/value-chains` | `CompanyController#getCompanyValueChains` | Companies | `CompanyApiTest#getCompanyValueChainsListsThem`; `#companyReadEndpointsRefuseAnonymousCallers`; `#companyReadEndpointsRejectForeignTenant` | Verified |
| `GET` | `/api/user/admin/list` | `UserController#adminListUsers` | Auth/Users | UserAuthApiTest#plainUserCannotListAllUsers; #systemAdminCanListAllUsers | Partial |
| `GET` | `/api/user/admin/profile/{id}` | `UserController#getProfileForAdmin` | Auth/Users | RegionalAdminUserScopeTest#regionalAdminCanReadProfileWithinOwnCompany; #regionalAdminCannotReadProfileOutsideOwnCompanies; #regionalAdminReadsUsersOfItsRegisteredCompany; #regionalAdminHasNoAccessThroughADeactivatedCompany; #adminProfileEndpointsRefuseAnonymousAndPlainUsers; #adminProfileEndpointsRefuseCompanyAdmins; #systemAdminReadsAnyProfile | Partial |
| `GET` | `/api/user/list` | `UserController#listUsers` | Auth/Users | UserListApiTest#userListRejectsAnonymousRequests; #ownCompanyUserListIsScopedToSharedActiveCompanies; #userListFiltersCannotWidenTheScope; #userListFiltersReturnExactlyTheMatchingColleagues | Partial |
| `GET` | `/api/user/profile` | `UserController#getProfileForUser` | Auth/Users | UserAuthApiTest#profileRequiresAuthentication; #accessCookieOpensProfile | Partial |
| `GET` | `/api/user/regional-admin/list` | `UserController#regionalAdminListUsers` | Auth/Users | RegionalAdminUserScopeTest#regionalAdminListIsScopedToOwnCompaniesAndUnassignedAccounts; #regionalAdminListRefusesAnonymousAndPlainUsers; #regionalAdminListRefusesCompanyAndSystemAdmins; #regionalAdminListIgnoresItsNonActiveCompanies; #regionalAdminListFiltersCannotWidenScope; #regionalAdminListFiltersReturnExactlyTheMatchingAccounts | Partial |
| `POST` | `/api/company/companyCustomers` | `CompanyController#createCompanyCustomer` | Companies | `CompanyApiTest#createCompanyCustomerStoresIt`; `#companyCustomerWritesRefuseAnonymousCallers`; `#companyCustomerWritesRejectForeignTenantWithoutChanges` | Verified |
| `POST` | `/api/company/create` | `CompanyController#createCompany` | Companies | CompanyApiTest#createRequiresAuthentication; #systemAdminCanCreateCompany | Partial |
| `POST` | `/api/company/execute/{action}` | `CompanyController#executeAction` | Companies | CompanyApiTest#systemAdminCanActivateCompany; #unrelatedPlainUserCannotExecuteAction | Partial |
| `POST` | `/api/company/userCustomers/add/{companyId}` | `CompanyController#addUserCustomer` | Farmers/plots | FarmerAndPlotApiTest#farmerStoredWithoutCountryIsReadableExportableAndFixable; #farmerCannotBeAddedToForeignCompany; #farmerWritesRefuseAnonymousCallers | Verified |
| `POST` | `/api/company/userCustomers/import/farmers/{companyId}/{documentId}` | `CompanyController#importFarmersSpreadsheet` | Farmers/plots | `FarmerImportDocumentAuthorizationTest`: uploader success, non-XLSX rejection, atomicity, duplicates, regional admin; `FarmerImportGeoDataEndToEndTest`: real template import | Verified |
| `POST` | `/api/company/userCustomers/import/farmers/{companyId}/{documentId}/confirm-plots` | `CompanyController#confirmImportedFarmerPlots` | Farmers/plots | `FarmerImportGeoDataEndToEndTest`: unauthenticated and non-enrolled regional admin denied; authorized confirmation and repeated request covered | Verified |
| `POST` | `/api/company/userCustomers/import/farmers/{companyId}/{documentId}/create-separate` | `CompanyController#createSeparateImportedFarmer` | Farmers/plots | `FarmerImportGeoDataEndToEndTest`: unauthenticated and non-enrolled regional admin denied; authorized import covered | Verified |
| `POST` | `/api/company/userCustomers/{id}/plots/add` | `CompanyController#createUserCustomerPlot` | Farmers/plots | FarmerAndPlotApiTest#plotCanBeAddedToOwnFarmer; #plotCannotBeAddedToForeignFarmer; #farmerWritesRefuseAnonymousCallers | Verified |
| `POST` | `/api/company/userCustomers/{id}/plots/{plotId}/updateGeoID` | `CompanyController#refreshGeoIDForUserCustomerPlot` | Farmers/plots | FarmerAndPlotApiTest#geoIdRefreshRecoversAfterProviderFailureAndRejectsForeignTenant; #geoIdRefreshOnForeignPlotIsRejected; #farmerWritesRefuseAnonymousCallers | Verified |
| `POST` | `/api/company/userCustomers/{id}/uploadGeoData` | `CompanyController#uploadUserCustomerGeoData` | Farmers/plots | FarmerAndPlotApiTest#geoDataUploadConvertsPolygonAreaToHectares; #foreignFarmerGeoDataUploadIsRejected; #farmerWritesRefuseAnonymousCallers | Verified |
| `POST` | `/api/user/admin/execute/{action}` | `UserController#activateUser` | Auth/Users | RegionalAdminUserActionTest#cannotPromoteToSystemAdmin; #canStillOnboard; #companyMembersCannotExecuteAnyAction; #systemAdminExecutesEveryAction; #actionsCheckTheirPreconditions; #adminsCannotActOnThemselves; #regionalAdminCannotActThroughDeactivatedOrForeignCompanies; #regionalAdminCannotDeactivateOrPromoteInItsCompanies; RegionalAdminUserScopeTest#regionalAdminCannotExecuteOnAnotherCompany; #regionalAdminCannotExecuteOnSelf; #anonymousAndPlainUserCannotExecuteAdminAction | Partial |
| `POST` | `/api/user/confirm_email` | `UserController#confirmEmail` | Auth/Users | UserAuthApiTest#confirmEmailAdvancesStatus; #confirmEmailRejectsUnknownToken | Partial |
| `POST` | `/api/user/login` | `UserController#login` | Auth/Users | UserAuthApiTest#loginIssuesBothCookies; #loginRejectsWrongPassword | Partial |
| `POST` | `/api/user/logout` | `UserController#logout` | Auth/Users | UserAuthApiTest#logoutClearsCookies | Partial |
| `POST` | `/api/user/refresh_authentication` | `UserController#refreshAuthentication` | Auth/Users | UserAuthApiTest#refreshIssuesNewAccessCookie; #refreshWithoutCookieIsRejected | Partial |
| `POST` | `/api/user/register` | `UserController#createUser` | Auth/Users | UserAuthApiTest#registerCreatesAnInactiveAccount; #registerRejectsIncompleteBody | Partial |
| `POST` | `/api/user/request_reset_password` | `UserController#requestResetPassword` | Auth/Users | UserAuthApiTest#resetRequestStoresAToken; #resetRequestForUnknownEmailRevealsNothing | Partial |
| `POST` | `/api/user/reset_password` | `UserController#resetPassword` | Auth/Users | UserAuthApiTest#resetWithValidTokenChangesThePassword; PasswordResetApprovalTest#resetDoesNotStartASessionForAnUnapprovedAccount | Partial |
| `PUT` | `/api/company/companyCustomers` | `CompanyController#updateCompanyCustomer` | Companies | `CompanyApiTest#updateCompanyCustomerChangesIt`; `#companyCustomerWritesRefuseAnonymousCallers`; `#companyCustomerWritesRejectForeignTenantWithoutChanges` | Verified |
| `PUT` | `/api/company/profile` | `CompanyController#updateCompany` | Companies | CompanyApiTest#updateAllowsCompanyAdmin; #updateRefusesUnrelatedUser | Partial |
| `PUT` | `/api/company/userCustomers/edit` | `CompanyController#updateUserCustomer` | Farmers/plots | FarmerAndPlotApiTest#farmerStoredWithoutCountryIsReadableExportableAndFixable; #foreignFarmerCannotBeEdited; #farmerWritesRefuseAnonymousCallers | Verified |
| `PUT` | `/api/user/admin/profile` | `UserController#adminUpdateProfile` | Auth/Users | RegionalAdminUserScopeTest#regionalAdminCanUpdateProfileWithinOwnCompany; #regionalAdminCannotUpdateProfileOutsideOwnCompanies; #regionalAdminEditsUsersOfItsRegisteredCompanyAndItself; #regionalAdminHasNoAccessThroughADeactivatedCompany; #systemAdminEditsAnyUser; #adminProfileUpdateIgnoresEmailRoleAndStatus; #adminProfileEndpointsRefuseAnonymousAndPlainUsers; #adminProfileEndpointsRefuseCompanyAdmins | Partial |
| `PUT` | `/api/user/profile` | `UserController#updateProfile` | Auth/Users | RegionalAdminUserScopeTest#activeUserCanUpdateOwnProfile; #ownProfileUpdateIgnoresFieldsTheCallerDoesNotOwn | Partial |

## Company user candidate lookup

| Method | Registered route | Handler | Area | Existing HTTP evidence | Status |
|---|---|---|---|---|---|
| `GET` | `/api/company/profile/{id}/user-candidate` | `CompanyController#findCompanyUserCandidate` | Companies | CompanyApiTest#companyUserCandidateRequiresCompanyAdministrationAndExactActiveEmail | Partial |
