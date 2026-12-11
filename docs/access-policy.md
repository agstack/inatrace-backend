# Access policy

> **First draft for review ([#168](https://github.com/agstack/inatrace-backend/issues/168)).** As
> agreed in #168, this first version is small. It says what each role is *meant* to be able to do,
> and marks every rule as intended, accidental or to decide, using the current tests and
> [`api-auth-coverage/`](api-auth-coverage/README.md) as evidence. Its first "to decide" item is #168
> itself: who should see deactivated accounts. The marks are proposals until the maintainers agree
> them. Nothing on this page changes the backend.
>
> - What the backend does today, route by route: [Roles and permissions](roles-and-permissions.md).
> - Which tests cover each route: [API authorization coverage](api-auth-coverage/README.md).

## How to read this page

| Mark | Means | What follows |
|---|---|---|
| ✅ **Intended** | The rule is the policy: a test asserts it, a commit or issue made it so, or the SASI admin guide states it. | A test pins it, if none does yet. |
| ⚠️ **Accidental** | The backend does it, but it breaks an intended rule or one of the [principles](#principles). | An issue and a fix that flips the test that pins it. |
| ❓ **To decide** | The evidence is missing or points both ways. | An answer to a [decision](#decisions) or an [open question](#open-questions). |

- **Tests** are named `Class#method`, under `src/test/java`. A test whose display name starts with
  "the current service" records today's behavior without endorsing it.
- **Code** is named `Class.method`, under `src/main/java`.
- The **SASI admin guide** is the
  [INATrace 2.0 Admin Guide](https://www.sustainable-supply-chains.org/fileadmin/INA/Wissen_Werkzeuge/INATrace/SASI_INATrace_2.0_Admin_guide_2025.pdf)
  (2025). Its "Roles and permissions" table (p. 6) names system admin, regional admin, company admin
  and company user.
- **D** and **Q** numbers, and principles 1–5, follow the comment
  ["Roles and access control: current and proposed"](https://github.com/agstack/inatrace-backend/pull/169#issuecomment-7083110778)
  on #169.
- A **member** is an account with any company role in that company; a **company admin** is a member
  with the `COMPANY_ADMIN` role. An account is **in scope** of a regional admin when it can reach it:
  see [the regional admin's scope](#the-regional-admins-scope).

## Principles

The ⚠️ accidental marks rest on these: if a principle is rejected, the marks that cite it become
❓ to decide.

1. The system role decides **what** an account can do; company membership decides **whose**
   accounts it can do it to. System admins are not limited by company when managing accounts.
2. A regional admin changes only `USER` accounts (and its own profile). A system admin can change
   any account, other system admins included. Nobody acts on itself through the execute route.
3. Only the role that can take something away can give it back. This covers deactivating and
   reactivating both accounts and companies.
4. Membership in a deactivated company gives a regional admin no access to that company's accounts.
5. The `actions` list sent to the UI comes from the same code as the server's check.
6. **One scope per role.** A role reaches the same accounts and companies on every route that does
   the same kind of thing.
7. **The frontend is not the control.** A restriction that only the frontend applies is not a
   restriction: the backend enforces it, or it is not policy.

## Rules for every role

These hold today and are ✅ intended:

- An anonymous request to a protected route is refused with a 401, and a signed-in account without
  the right with a 403. Neither discloses the refused records or changes anything
  (`RegionalAdminUserScopeTest#adminProfileEndpointsRefuseAnonymousAndPlainUsers`, and the matrices
  in [`api-auth-coverage/`](api-auth-coverage/README.md)). A request the caller may make but whose
  preconditions fail, such as an admin acting on itself, is a 400.
- Only `ACTIVE` accounts sign in. Status and role are read again on every request, so a deactivation
  or a role change takes effect on the account's next request (`UserAuthApiTest#loginRejectsUnconfirmedAndConfirmedEmail`,
  `#loginRejectsDeactivated`, `#accessCookieIsRejectedAfterUserIsDeactivated`,
  `#accessCookieDoesNotKeepAnOldAdministratorRole`).
- No admin changes its own status or role (`RegionalAdminUserActionTest#adminsCannotActOnThemselves`).
- Only a system admin grants or removes the system admin and regional admin roles (#129;
  `RegionalAdminUserActionTest#cannotChangeAdminRoles`, `#cannotPromoteToSystemAdmin`).

## Capability matrix: system roles

What the system role gives, whatever the account's memberships; what a company role gives (next
section) comes on top. Each item in a cell starts with its mark: ✅ intended first, then
⚠️ accidental, then ❓ to decide. An accidental item names the [principle](#principles) it breaks;
an item to decide names the [decision](#decisions) or [open question](#open-questions) that settles
it.

| System role | Read | Write | Export | Administer |
|---|---|---|---|---|
| Anonymous | ✅ Published labels, with their batch lookup, authenticity and origin checks and feedback list<br>✅ Knowledge blogs of a product that has a published label<br>✅ QR-code histories, public media, settings flagged public | ✅ Feedback on a published label | ✅ None | ✅ None |
| `USER` | ✅ Its own profile; codebooks, countries and global settings | ✅ Its own name, surname and language | ✅ None | ✅ None: no account lists, no admin routes, no new companies<br>✅ On a `DEMO` instance only, a new account is active at once and company admin of every active company<br>⚠️ Its profile offers `CREATE_COMPANY`, which the server refuses (principle 5) |
| `REGIONAL_ADMIN` | As `USER`, plus:<br>✅ Accounts that share an `ACTIVE` company with it<br>⚠️ A different scope on each route: see [the scope table](#the-regional-admins-scope) (principle 6)<br>❓ Accounts that share only a `REGISTERED` company with it (D10)<br>❓ Every account with no company, across the instance (D1)<br>❓ `DEACTIVATED` accounts: hidden from its list, shown on the profile route (D7, #168) | As `USER`, plus:<br>⚠️ Links any company of the instance to a product of its companies (principle 7) | ✅ None of its own | ✅ Creates companies<br>✅ Confirms and activates new accounts in its scope<br>✅ Adds and removes members of its companies, and sets their company role<br>✅ Never deactivates an account (D2 asks to confirm it)<br>✅ Never deactivates or merges a company<br>⚠️ Reactivates `DEACTIVATED` accounts in its scope, undoing a system admin (principle 3, #168)<br>⚠️ Edits, confirms and activates system and regional admins (principle 2)<br>⚠️ Activating a company reactivates its `DEACTIVATED` members (principle 3; D4 asks to confirm it)<br>⚠️ Reactivates a `DEACTIVATED` company it belongs to (principle 3)<br>❓ Activating a company activates its `UNCONFIRMED` members (D5)<br>❓ Activates a `REGISTERED` company it belongs to (D12)<br>❓ Adds an account from outside its companies to one of them (Q1)<br>❓ Sets its own company role, so it can make itself company admin (D9) |
| `SYSTEM_ADMIN` | As `USER`, plus:<br>✅ Every account, `DEACTIVATED` ones included, and every company's profile and members<br>✅ On `GET user/list`, only the members of its own `ACTIVE` companies; `GET user/regional-admin/list` is refused to it<br>❓ A company's stock orders, products and labels without being a member, but not its farmers, plots and customers (Q5) | As `USER`, plus:<br>✅ Global settings<br>❓ A company's products and labels without being a member; creating a product, and changing the profile, facilities, processing actions, farmers, plots or customers, need membership (Q5) | ❓ Only as a member, except stock-order GeoJSON and label instructions (Q5) | ✅ The status, role and memberships of every account and company, except its own<br>✅ Cannot deactivate a system admin<br>⚠️ The actions a profile offers differ from what `execute` accepts (principle 5)<br>⚠️ Activating a company reactivates its `DEACTIVATED` members (principle 3; D4 asks to confirm it)<br>❓ Deactivating a regional admin keeps its role (D3)<br>❓ Cannot deactivate an `UNCONFIRMED` account (D11)<br>❓ Promotes a regional admin to system admin, or demotes a system admin to regional admin, in one step (D8)<br>❓ Activating a company activates its `UNCONFIRMED` members (D5) |

Evidence:

- **Anonymous.** ✅ [`37-public.md`](api-auth-coverage/37-public.md) ("intentionally anonymous");
  `PublicLabelApiTest#publishedLabelIsAnonymousButDraftLandingAndFeedbackCreationAreWithdrawn`,
  `#publishedLabelDerivedRoutesRemainAvailableAndDraftRoutesAreWithdrawn`,
  `#unpublishingTheLastPublishedLabelWithdrawsPublicMediaAndKnowledgeBlogs`,
  `#qrFilesLoggingAndPublicSettingsWorkWithoutASession`; commit `0c431f98` (#63), which withdrew an
  unpublished label's batches, checks, feedback list and media.
- **`USER`.** ✅ `UserAuthApiTest#accessCookieOpensProfile`, `#plainUserCannotListAllUsers`;
  `RegionalAdminUserScopeTest#activeUserCanUpdateOwnProfile`, `#adminProfileEndpointsRefuseAnonymousAndPlainUsers`;
  `CompanyApiTest#createRefusesPlainUser`; [`38-codebooks.md`](api-auth-coverage/38-codebooks.md#effective-policy);
  [`39-files-reporting.md`](api-auth-coverage/39-files-reporting.md); `DEMO`: commit `1a5bd56d` and
  `UserService.createUser` (untested). ⚠️ `UserService.getProfileForUser` offers `CREATE_COMPANY`
  (untested); `CompanyApiTest#createRefusesPlainUser` refuses it.
- **`REGIONAL_ADMIN`.** ✅ The SASI admin guide, p. 6 (creates companies, activates new users, adds
  users it activated to companies it created or belongs to);
  `RegionalAdminUserScopeTest#regionalAdminCanReadProfileWithinOwnCompany`;
  `CompanyApiTest#regionalAdminCanCreateCompany`, `#enrolledRegionalAdminCannotDeactivateCompany`,
  `#enrolledRegionalAdminCannotMergeCompany`, `#enrolledRegionalAdminCanAddUser` (adding a member;
  removing one and setting a role are read from `CompanyService.executeAction`, untested);
  `RegionalAdminUserActionTest#canStillOnboard`, `#regionalAdminOnboardsUsersOfRegisteredAndSharedCompanies`,
  `#regionalAdminCannotDeactivateOrPromoteInItsCompanies`.
  ⚠️ `RegionalAdminUserActionTest#regionalAdminReactivatesADeactivatedUser`;
  `RegionalAdminUserScopeTest#regionalAdminEditsASystemAdminOfASharedCompany`; untested, read from
  the code: `ProductApiTools.updateProduct` (linking companies; the SASI admin guide, p. 6, allows
  only companies it created or is part of), `UserService.changeUserStatus` (confirming and
  activating admin accounts), `UserQueries.activateUsersForCompany` (members),
  `CompanyService.executeAction` (companies). ❓ [The scope table](#the-regional-admins-scope);
  `CompanyApiTest#enrolledRegionalAdminCanAddUser` adds an account with no company; untested, read
  from the code: an account from another company (`CompanyService.addUserToCompany`; the SASI admin
  guide, p. 6, allows only users it activated), `UserQueries.activateUsersForCompany`,
  `CompanyService.executeAction` (company activation, own company role).
- **`SYSTEM_ADMIN`.** ✅ Accounts: `RegionalAdminUserScopeTest#systemAdminReadsAnyProfile`,
  `#systemAdminActionsFollowTheUsersStatusAndRole` (reads a `DEACTIVATED` account),
  `#regionalAdminListRefusesCompanyAndSystemAdmins`; `UserAuthApiTest#systemAdminCanListAllUsers`
  checks only that the list answers, and `UserService.adminUserListQueryObject` has no status filter;
  `UserListApiTest#systemAdminWithoutACompanyGetsAnEmptyList`, `#companyUserListIsCompanyScopedForAdministratorsAsWell`;
  `RegionalAdminUserActionTest#systemAdminExecutesEveryAction`, `#systemAdminCanChangeRoles`,
  `#actionsCheckTheirPreconditions`. Companies: `CompanyApiTest#adminListShowsAllCompaniesToSystemAdmin`,
  `#getCompanyAllowsUnrelatedSystemAdmin` (profile; the member list, `CompanyService.getCompanyUsers`,
  makes the same check, untested), `#systemAdminCanActivateCompany`, `#systemAdminCanDeactivateCompany`,
  `#systemAdminCanMergeCompanies`, `#setUserCompanyRoleChangesRole`, `#removeUserFromCompanyDropsMembership`.
  Settings: `CommonFileApiAuthTest#onlySystemAdminCanMutateGlobalSettingsWithoutChangingThemOnRefusal`.
  ⚠️ `RegionalAdminUserScopeTest#systemAdminActionsFollowTheUsersStatusAndRole` offers
  `DEACTIVATE_USER` on a system admin, which `RegionalAdminUserActionTest#actionsCheckTheirPreconditions`
  shows `execute` refusing; `UserService.getProfileForAdmin` never offers `CONFIRM_USER_EMAIL` or a
  one-step role change, which `execute` accepts (untested). `UserQueries.activateUsersForCompany`
  (untested). ❓ Company data:
  `StockOrderApiAuthTest#productlessStockReadsAllowOwnerAndSystemAdminsWithoutWeakeningTenantBoundaries`
  (stock orders, GeoJSON), `ProductAndLabelApiTest#productListsAndFinalProductCompanyListRemainBoundToTheirUserOrCompany`
  (product list), `CompanyApiTest#updateRefusesUnenrolledSystemAdmin`,
  `#updateAllowsEnrolledSystemAdminWithoutCompanyAdminRole`, [`35-supply-chain.md`](api-auth-coverage/35-supply-chain.md);
  untested, read from the code: `ProductQueries` and `ProductService` (products, labels, label
  instructions), `PermissionsUtil.checkUserIfCompanyEnrolled` (farmers, plots, customers). Accounts:
  `RegionalAdminUserActionTest#systemAdminExecutesEveryAction` (role kept),
  `#actionsCheckTheirPreconditions` (`UNCONFIRMED`); `UserService.setUserSystemAdmin`,
  `.setUserRegionalAdmin` (one step, untested).

## Capability matrix: company roles

What a company role gives inside that company. It gives nothing in another company, except what an
associated company (one linked to a product) may see of that product. The cells read as above.

| Company role | Read | Write | Export | Administer |
|---|---|---|---|---|
| `COMPANY_USER` | ✅ Its company's profile, members, farmers, plots, customers, facilities, processing actions, stock and processing orders, payments, products and labels; some records of associated companies<br>❓ Keeps its read and write access while the company is `REGISTERED` or `DEACTIVATED` (Q3) | ✅ Farmers, plots, customers, stock and processing orders, payments, labels, batches and knowledge blogs; edits to its company's products<br>❓ Creates products, which the SASI admin guide, p. 6, does not allow a company user (Q10) | ✅ Farmer spreadsheet, GeoJSON, deliveries, payments, dashboards and label instructions | ✅ None |
| `MANAGER`, `ACCOUNTANT` | ❓ As `COMPANY_USER`: the backend gives these roles nothing of their own, and only the frontend restricts them (Q4, principle 7) | ❓ As `COMPANY_USER` (Q4) | ❓ As `COMPANY_USER` (Q4) | ✅ None |
| `COMPANY_ADMIN` | As `COMPANY_USER`, plus:<br>✅ Finds an active account by its exact email | As `COMPANY_USER`, plus:<br>✅ The company profile, facilities and processing actions; deletes stock and processing orders<br>✅ Its changes to a product's associated companies are ignored | ✅ As `COMPANY_USER` | ✅ Adds and removes members, and sets their company role<br>✅ Adds accounts from outside its company, found by exact email or by id<br>✅ Merges its company into another one it also administers (D6 asks to confirm it)<br>⚠️ Activates or deactivates its own company, though only system admins are offered these actions (principles 3 and 5)<br>❓ Demotes or removes any member: other company admins, itself and the last company admin included (Q7)<br>❓ Adds and removes members through `PUT company/profile`, without a company role (Q8) |

Evidence:

- **`COMPANY_USER`.** ✅ [`existing.md`](api-auth-coverage/existing.md),
  [`35-supply-chain.md`](api-auth-coverage/35-supply-chain.md),
  [`36-products-consumer-labels.md`](api-auth-coverage/36-products-consumer-labels.md) and
  [`39-files-reporting.md`](api-auth-coverage/39-files-reporting.md), and the tests they cite
  (`FarmerAndPlotApiTest`, `StockOrderApiAuthTest`, `PaymentApiAuthTest`, `FacilityApiAuthTest`,
  `ProductAndLabelApiTest`, `MultiTenantIsolationTest`); `CompanyApiTest#enrolledPlainCompanyUserCannotExecuteAdminAction`,
  `#updateRefusesPlainCompanyUser`; `RegionalAdminUserActionTest#companyMembersCannotExecuteAnyAction`.
  ❓ `PermissionsUtil` checks membership, not the company's status (untested);
  [`36-products-consumer-labels.md`](api-auth-coverage/36-products-consumer-labels.md) ("Enrolled in
  requested company") for products.
- **`MANAGER`, `ACCOUNTANT`.** ❓ No backend code or test refers to them outside `CompanyUserRole`,
  and the SASI admin guide names neither; the frontend restricts them in `stock-core-tab.component.ts`
  (`inatrace-frontend`). ✅ `CompanyService.isCompanyAdmin` checks for `COMPANY_ADMIN` only.
- **`COMPANY_ADMIN`.** ✅ `CompanyApiTest#companyUserCandidateRequiresCompanyAdministrationAndExactActiveEmail`,
  `#updateAllowsCompanyAdmin`, `#enrolledCompanyAdminCanExecuteAction` (adding a member by id;
  removing one and setting a role are read from `CompanyService.executeAction`, untested),
  `#adminOfBothCompaniesCanMergeThem`, `#companyAdminCannotMergeIntoAnUnrelatedCompany`;
  [`35-supply-chain.md`](api-auth-coverage/35-supply-chain.md) (facilities, processing actions,
  deletes); the SASI admin guide, p. 20 (company profile); associated companies: the SASI admin
  guide, p. 6 (company admins do not link companies to products) and `ProductApiTools.updateProduct`
  (untested); commit `ca8043cc` (accounts from outside; the SASI admin guide, p. 6, says company
  admins cannot add users, and needs updating) and commit `11a12506` (merging).
  ⚠️ `CompanyService.executeAction` accepts the status actions from a company admin and
  `CompanyService.getCompany` offers them to system admins only (both untested for a company admin;
  `CompanyApiTest#getCompanyOffersManagementActionsOnlyToSystemAdmin` checks a system admin and a
  plain member). ❓ `CompanyService.executeAction` (demoting admins, untested); `CompanyApiTools.updateCompanyWithUsers`
  (untested).

## First to decide: who sees deactivated accounts (#168)

Today the three account lists disagree. For the same company, a regional admin sees its deactivated
colleagues on `GET user/list`, which it can call as a member, but not on its own list:

| Route | Caller | `DEACTIVATED` accounts | Mark | Evidence |
|---|---|---|---|---|
| `GET user/list` | Any member, admins included | Listed, for its `ACTIVE` companies | ✅ Intended | `UserListApiTest#deactivatedAndUnconfirmedColleaguesAreListedByDefault`, `#neitherCompanyRoleNorUserRoleChangesTheResultSet` (a regional admin sees the same), `#userListIgnoresMembershipOfANonActiveCompany` |
| `GET user/admin/list` | System admin | Listed, every one | ✅ Intended: only a system admin reactivates (principle 3) | `UserService.adminUserListQueryObject` has no status filter (untested: `UserAuthApiTest#systemAdminCanListAllUsers` checks only that the list answers) |
| `GET user/regional-admin/list` | Regional admin | Not listed, not even those of its own companies | ❓ To decide: D7 | `RegionalAdminUserScopeTest#regionalAdminListIsScopedToOwnCompaniesAndUnassignedAccounts`, `#regionalAdminListIgnoresItsNonActiveCompanies` |
| `GET user/admin/profile/{id}` | Regional admin | Shown, when in its scope | ❓ To decide: D7 | `RegionalAdminUserScopeTest#regionalAdminActionsAreLimitedToOnboarding` |
| `POST user/admin/execute/ACTIVATE_USER` | Regional admin | Reactivated, when in its scope | ⚠️ Accidental: principle 3 | `RegionalAdminUserActionTest#regionalAdminReactivatesADeactivatedUser` ("the current service") |

**D7: should a regional admin see `DEACTIVATED` accounts?** A system admin does, and should: it is
the one role that can reactivate them. For the regional admin, #168 offers two ways to make the lists
agree:

| Option | `GET user/regional-admin/list` | `GET user/list` | What else changes |
|---|---|---|---|
| **A. Regional admins see them** (proposed in the #169 comment) | Lists `DEACTIVATED` accounts that share an `ACTIVE` or `REGISTERED` company with it; not those with no company | Unchanged | Seeing is not reactivating: `ACTIVATE_USER` on a `DEACTIVATED` account becomes system admin only. The frontend's user list offers "Activate" on every `DEACTIVATED` row, so it must stop offering it to regional admins |
| **B. Only system admins see them** | Unchanged | Stops listing `DEACTIVATED` members | Members lose sight of deactivated colleagues, and `GET user/admin/profile/{id}` must stop showing them to regional admins |

The issue's two other questions:

1. **Accounts of the regional admin's `REGISTERED` and `DEACTIVATED` companies.** Its list counts only
   its `ACTIVE` companies, while the profile, update and execute routes also count `REGISTERED` ones:
   ⚠️ accidental, the routes should agree (principle 6). Which should count is D10; the proposal is
   `REGISTERED` yes and `DEACTIVATED` no. A `DEACTIVATED` company already opens none of its accounts on
   any of the four routes: ✅ intended (principle 4;
   `RegionalAdminUserScopeTest#regionalAdminListIgnoresItsNonActiveCompanies`,
   `#regionalAdminHasNoAccessThroughADeactivatedCompany`,
   `RegionalAdminUserActionTest#regionalAdminCannotActThroughDeactivatedOrForeignCompanies`).
2. **Activating and deactivating.** A regional admin cannot deactivate anyone, even in its own
   companies: ✅ intended (D2 asks to confirm it; the SASI admin guide, p. 6, gives regional admins
   the activation of *new* users only;
   `RegionalAdminUserActionTest#regionalAdminCannotDeactivateOrPromoteInItsCompanies`). It can
   reactivate a `DEACTIVATED` account: ⚠️ accidental (principle 3). It cannot do so for an account of
   another company (`RegionalAdminUserActionTest#regionalAdminCannotActThroughDeactivatedOrForeignCompanies`),
   only for one that shares an `ACTIVE` or `REGISTERED` company with it, or for any account with no
   company, whichever regional admin asks (D1; read from `UserService.changeUserStatus`, untested).

## The account routes

| Route | What it does | Who may call it |
|---|---|---|
| `GET /api/user/list` | Lists the members of the caller's companies | Any signed-in account |
| `GET /api/user/admin/list` | Lists every account | System admins |
| `GET /api/user/regional-admin/list` | Lists the accounts in a regional admin's scope | Regional admins |
| `GET /api/user/admin/profile/{id}` | Reads an account, with the actions the UI may offer | System and regional admins |
| `PUT /api/user/admin/profile` | Changes an account's name, surname and language | System and regional admins |
| `POST /api/user/admin/execute/{action}` | Confirms, activates or deactivates an account, or changes its system role | System and regional admins |

The tests for each route are listed in [`existing.md`](api-auth-coverage/existing.md).

## The regional admin's scope

A regional admin reaches an account only if the account is in its scope. Today each route draws the
scope differently:

| Account | `regional-admin/list` | `admin/profile/{id}` | `PUT admin/profile` | `execute` | In scope? |
|---|:---:|:---:|:---:|:---:|---|
| Shares an `ACTIVE` company with it | ✓ | ✓ | ✓ | ✓ | ✅ Intended |
| Shares only a `REGISTERED` company with it | ✗ | ✓ | ✓ | ✓ | ❓ To decide: D10 |
| Shares only a `DEACTIVATED` company with it | ✗ | ✗ | ✗ | ✗ | ✅ Intended: out of scope (principle 4) |
| Has no company | ✓ | ✓ | ✗ | ✓ | ❓ To decide: D1 |
| Is `DEACTIVATED`, and shares a company with it | ✗ | ✓ | ✓ | ✓ | ❓ To decide: D7 |
| Is `DEACTIVATED`, and has no company | ✗ | ✓ | ✗ | ✓ | ❓ To decide: D7 |

A row with both ✓ and ✗ means the routes disagree. That is ⚠️ accidental whichever way the
decision goes (principle 6).

Proposed in the #169 comment: `ACTIVE` and `REGISTERED` companies count and `DEACTIVATED` ones do not;
accounts with no company stay in scope; a `DEACTIVATED` account is listed and read through a shared
company only, and is never edited or reactivated by a regional admin; and all four routes agree.

Evidence. Four cells are read from the code and untested: a `DEACTIVATED` account with no company on
profile read, profile update and execute, and a `DEACTIVATED` account in a shared company on profile
update. Tests pin the other cells:

- List: `RegionalAdminUserScopeTest#regionalAdminListIgnoresItsNonActiveCompanies`.
- Profile read: `RegionalAdminUserScopeTest#regionalAdminCanReadProfileWithinOwnCompany`,
  `#regionalAdminReadsUsersOfItsRegisteredCompany`, `#regionalAdminHasNoAccessThroughADeactivatedCompany`,
  `#regionalAdminCanReadUnassignedProfile`, `#regionalAdminActionsAreLimitedToOnboarding`.
- Profile update: `RegionalAdminUserScopeTest#regionalAdminCanUpdateProfileWithinOwnCompany`,
  `#regionalAdminEditsUsersOfItsRegisteredCompanyAndItself`, `#regionalAdminHasNoAccessThroughADeactivatedCompany`,
  `#regionalAdminCannotUpdateUnassignedProfile`.
- Execute: `RegionalAdminUserActionTest#regionalAdminOnboardsUsersOfRegisteredAndSharedCompanies`,
  `#regionalAdminCannotActThroughDeactivatedOrForeignCompanies`, `#canStillOnboard`,
  `#regionalAdminReactivatesADeactivatedUser`.

## Decisions

Proposed answers, from the #169 comment for D1–D9. A proposed answer is a suggestion, not an
agreement. D7 is #168 and comes first.

| # | Question | Proposed answer |
|---|---|---|
| D7 | **Can a regional admin see `DEACTIVATED` accounts (#168)?** | Yes, list and view only, when they share an `ACTIVE` or `REGISTERED` company (option A above). Not when the account has no company. System admins keep seeing every account in `GET user/admin/list` |
| D1 | Do accounts with no company stay in a regional admin's scope? | Yes; the frontend's regional user search uses that list. A `DEACTIVATED` account with no company stays out (D7) |
| D2 | Can a regional admin deactivate accounts? | No, as today |
| D3 | Does a deactivated regional admin keep its role? | Yes, as today; safe once only system admins can reactivate |
| D4 | Does activating a company reactivate its `DEACTIVATED` members? | No, for any caller |
| D5 | Does activating a company activate its `UNCONFIRMED` members? | No; they stay `UNCONFIRMED`. `CONFIRMED_EMAIL` members still become `ACTIVE` |
| D6 | May a company admin merge two companies it administers? | Yes, as today, although it deactivates one of them |
| D8 | Can a system admin promote a regional admin to system admin, and demote another system admin to regional admin, in one step? | Yes, as today |
| D9 | Can a regional admin set its own company role? | No; a company admin of that company or a system admin does it |
| D10 | Which of a regional admin's companies put an account in its scope, on all four account routes alike? | `ACTIVE` and `REGISTERED`, not `DEACTIVATED` |
| D11 | May a system admin deactivate an `UNCONFIRMED` account, for example a spam sign-up? | Yes; the role is still kept, and a system admin still cannot be deactivated |
| D12 | May a regional admin activate a `REGISTERED` company it is a member of? | Yes, from `REGISTERED` only; a `DEACTIVATED` company is for a system admin to reactivate |

## Open questions

No answer is proposed for these. Q1–Q5, Q7 and Q8 follow the #169 comment; Q10 is new.

| # | Question |
|---|---|
| Q1 | May a regional admin add an account from another company to one of its own, and then act on that account? |
| Q2 | Every regional admin sees every account with no company. Narrowing that needs a region on accounts and companies: is one wanted? |
| Q3 | Should company, farmer and supply-chain routes check the company's status, so that the members of a `DEACTIVATED` company lose access? |
| Q4 | Should `MANAGER` and `ACCOUNTANT` have rights of their own, enforced by the backend, or be documented as labels only? |
| Q5 | Does a system admin need membership to read or change a company's working data? |
| Q7 | May a company admin demote or remove other company admins, the last one included? |
| Q8 | Should `PUT company/profile` still add and remove members outside the execute actions, and without a company role? |
| Q10 | May a company user create products, as the backend allows, or only a company admin, as the SASI admin guide says? |

## What happens next

- Once D7 is answered, the #78 tests that pin how `GET user/regional-admin/list` treats
  `DEACTIVATED` accounts either stay or are flipped
  (`RegionalAdminUserScopeTest#regionalAdminListIsScopedToOwnCompaniesAndUnassignedAccounts`,
  `#regionalAdminListIgnoresItsNonActiveCompanies`).
- Each ⚠️ accidental row gets an issue and a fix that flips the test that pins it today.
- Each ❓ to-decide row becomes intended or accidental once its decision or question is answered.
- Each ✅ intended row without a test gets one, an area per pull request.
