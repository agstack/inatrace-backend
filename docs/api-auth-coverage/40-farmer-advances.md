# Farmer advance authorization matrix — #231/#232

The 3.1.0 advance ledger adds `AdvancePaymentController` and `AdvanceAllocationController` with nine operations.
The controllers are additive: `PUT /chain/payment` keeps its existing behavior
when the new advance fields are absent. Tests use the shared MySQL Testcontainer, `@SpringBootTest`,
MockMvc with the real filter chain, and `TokenService` access cookies.

The role split follows the accepted decision: `COMPANY_USER`, `MANAGER`,
`ACCOUNTANT` and `COMPANY_ADMIN` record and read; only `MANAGER` and
`COMPANY_ADMIN` confirm advances and approve adjustments. A caller must also be
enrolled in the paying company. Foreign-tenant and anonymous requests must not
receive the advance marker or mutate the ledger.

| Method | `/api` route | Expected authorization boundary | Evidence | Status |
|---|---|---|---|---|
| PUT | `/api/chain/advance-payment` | Enrolled in paying company; farmer and collection point in the same tenant; only a recorded advance without allocations is editable | `AdvancePaymentApiTest#recordsAReceiptAndConfirmsOnlyWithManagerPermission`; `#tenantAndAnonymousRequestsDoNotLeakTheAdvance`; `#validatesSeasonCurrencyAndTenantReferences`; `#recordedAdvanceCanBeEditedButConfirmedAdvanceCannot` | Verified |
| GET | `/api/chain/advance-payment/{id}` | Enrolled in paying company; adjustment history and open balance included | `AdvancePaymentApiTest#adminCanConfirmAndAllRolesCanRead`; `#tenantAndAnonymousRequestsDoNotLeakTheAdvance` | Verified |
| GET | `/api/chain/advance-payment/list/company/{id}` | Enrolled in path company; season, farmer, collection point and status filters stay inside that company | `AdvancePaymentApiTest#companyListFiltersBySeasonStatusFarmerAndCollectionPoint`; `#tenantAndAnonymousRequestsDoNotLeakTheAdvance` | Verified |
| POST | `/api/chain/advance-payment/{id}/confirm` | `MANAGER` or `COMPANY_ADMIN` of the paying company; receipt document required; bookkeeper and accountant refused | `AdvancePaymentApiTest#recordsAReceiptAndConfirmsOnlyWithManagerPermission`; `#adminCanConfirmAndAllRolesCanRead` | Verified |
| POST | `/api/chain/advance-payment/{id}/adjustment` | Enrolled in paying company; any recording role; correction/reversal starts `RECORDED` and is approved separately | `AdvancePaymentApiTest#bookkeeperRecordsReversalAndManagerApprovesIt`; `#correctionChangesOpenAmountWithoutClosingTheAdvance`; `#tenantAndAnonymousRequestsDoNotLeakTheAdvance` | Verified |
| POST | `/api/chain/advance-payment/adjustment/{id}/confirm` | `MANAGER` or `COMPANY_ADMIN` of the paying company; a reversal closes the advance and frees the farmer/season slot only here | `AdvancePaymentApiTest#bookkeeperRecordsReversalAndManagerApprovesIt` | Verified |
| GET | `/api/chain/advance-allocation/list/company/{id}` | Enrolled in path company; season, farmer, collection point, delivery and status filters stay inside that company | `AdvanceAllocationApiTest#allocationListAndSummaryReturnTheCompanyTotals`; `#foreignTenantCannotCreateOrReadDeductions` | Verified |
| POST | `/api/chain/advance-allocation/{id}/confirm` | `MANAGER` or `COMPANY_ADMIN` of the advance paying company; a reversed deduction cannot be confirmed | `AdvanceAllocationApiTest#createsOffsetPaymentAndAllocationAndReducesBothBalances` | Verified |
| GET | `/api/chain/advance-payment/summary/company/{id}` | Enrolled in path company; grouping by farmer, collection point or company | `AdvanceAllocationApiTest#allocationListAndSummaryReturnTheCompanyTotals`; `#foreignTenantCannotCreateOrReadDeductions` | Verified |

## Notes

- `PUT` rejects a second active advance for the same farmer and season with
  `409 CONFLICT`; the unique `activeSeasonKey` constraint is the final guard.
- A recorded adjustment already affects the open balance, mirroring the
  delivery-allocation rule. Approval is the supervisor's audit decision.
- A full `ADVANCE_REVERSAL` must equal the negative open amount. A `CORRECTION`
  cannot close the advance or raise it above the original amount; closing uses a
  reversal.
- The #232 delivery allocation is created through `PUT /api/chain/payment` when
  `paymentType=OFFSETTING` and `advanceAmount > 0`; the legacy offset without
  those fields remains unchanged. A deduction is recorded immediately and is
  confirmed by its own endpoint.
