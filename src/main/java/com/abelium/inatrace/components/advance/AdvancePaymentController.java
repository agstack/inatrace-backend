package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.api.ApiPaginatedRequest;
import com.abelium.inatrace.api.ApiPaginatedResponse;
import com.abelium.inatrace.api.ApiResponse;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.advance.api.ApiAdvanceAdjustment;
import com.abelium.inatrace.components.advance.api.ApiAdvancePayment;
import com.abelium.inatrace.components.advance.api.ApiAdvanceSummary;
import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;
import com.abelium.inatrace.security.service.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** REST controller for farmer advances recorded before delivery. */
@RestController
@RequestMapping("/chain/advance-payment")
public class AdvancePaymentController {

    private final AdvancePaymentService advancePaymentService;

    @Autowired
    public AdvancePaymentController(AdvancePaymentService advancePaymentService) {
        this.advancePaymentService = advancePaymentService;
    }

    @PutMapping
    @Operation(summary = "Create or update a farmer advance. Only a recorded advance without allocations can be edited.")
    public ApiResponse<ApiAdvancePayment> createOrUpdateAdvancePayment(
            @Valid @RequestBody ApiAdvancePayment apiAdvancePayment,
            @AuthenticationPrincipal CustomUserDetails authUser) throws ApiException {

        return new ApiResponse<>(advancePaymentService.createOrUpdateAdvancePayment(apiAdvancePayment, authUser));
    }

    @GetMapping("{id}")
    @Operation(summary = "Get a farmer advance with its adjustment history and open balance.")
    public ApiResponse<ApiAdvancePayment> getAdvancePayment(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Advance payment ID", required = true) @PathVariable("id") Long id)
            throws ApiException {

        return new ApiResponse<>(advancePaymentService.getAdvancePayment(id, authUser));
    }

    @GetMapping("list/company/{id}")
    @Operation(summary = "List farmer advances for a company.")
    public ApiPaginatedResponse<ApiAdvancePayment> listAdvancePayments(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid ApiPaginatedRequest request,
            @Valid @Parameter(description = "Company ID", required = true) @PathVariable("id") Long companyId,
            @Valid @Parameter(description = "Season filter") @RequestParam(value = "season", required = false) String season,
            @Valid @Parameter(description = "Farmer ID filter") @RequestParam(value = "farmerId", required = false) Long farmerId,
            @Valid @Parameter(description = "Collection point ID filter") @RequestParam(value = "collectionPointId", required = false) Long collectionPointId,
            @Valid @Parameter(description = "Advance status filter") @RequestParam(value = "status", required = false) AdvancePaymentStatus status)
            throws ApiException {

        return new ApiPaginatedResponse<>(advancePaymentService.listAdvancePayments(
                request,
                new AdvancePaymentQueryRequest(companyId, season, farmerId, collectionPointId, status),
                authUser));
    }

    @GetMapping("summary/company/{id}")
    @Operation(summary = "Summarise farmer advance balances for a company.")
    public ApiResponse<ApiAdvanceSummary> getAdvanceSummary(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Company ID", required = true) @PathVariable("id") Long companyId,
            @Valid @Parameter(description = "Season filter") @RequestParam(value = "season", required = false) String season,
            @Valid @Parameter(description = "Farmer ID filter") @RequestParam(value = "farmerId", required = false) Long farmerId,
            @Valid @Parameter(description = "Collection point ID filter") @RequestParam(value = "collectionPointId", required = false) Long collectionPointId,
            @Valid @Parameter(description = "Grouping dimension") @RequestParam(value = "groupBy", required = false) AdvanceSummaryGroupBy groupBy)
            throws ApiException {

        return new ApiResponse<>(advancePaymentService.getSummary(
                companyId, season, farmerId, collectionPointId, groupBy, authUser));
    }

    @PostMapping("{id}/confirm")
    @Operation(summary = "Confirm a recorded advance. The receipt document must be attached first.")
    public ApiResponse<ApiAdvancePayment> confirmAdvancePayment(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Advance payment ID", required = true) @PathVariable("id") Long id)
            throws ApiException {

        return new ApiResponse<>(advancePaymentService.confirmAdvancePayment(id, authUser));
    }

    @PostMapping("{id}/adjustment")
    @Operation(summary = "Record a correction or reversal. A supervisor still has to approve it.")
    public ApiResponse<ApiAdvanceAdjustment> createAdjustment(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Advance payment ID", required = true) @PathVariable("id") Long id,
            @Valid @RequestBody ApiAdvanceAdjustment adjustment) throws ApiException {

        return new ApiResponse<>(advancePaymentService.createAdjustment(id, adjustment, authUser));
    }

    @PostMapping("adjustment/{id}/confirm")
    @Operation(summary = "Approve a recorded correction or reversal.")
    public ApiResponse<ApiAdvanceAdjustment> confirmAdjustment(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Adjustment ID", required = true) @PathVariable("id") Long id)
            throws ApiException {

        return new ApiResponse<>(advancePaymentService.confirmAdjustment(id, authUser));
    }
}
