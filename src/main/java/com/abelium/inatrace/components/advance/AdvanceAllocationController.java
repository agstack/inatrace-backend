package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.api.ApiPaginatedRequest;
import com.abelium.inatrace.api.ApiPaginatedResponse;
import com.abelium.inatrace.api.ApiResponse;
import com.abelium.inatrace.api.errors.ApiException;
import com.abelium.inatrace.components.advance.api.ApiAdvanceAllocation;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocationStatus;
import com.abelium.inatrace.security.service.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** REST controller for delivery deductions against farmer advances. */
@RestController
@RequestMapping("/chain/advance-allocation")
public class AdvanceAllocationController {

    private final AdvanceAllocationService advanceAllocationService;

    @Autowired
    public AdvanceAllocationController(AdvanceAllocationService advanceAllocationService) {
        this.advanceAllocationService = advanceAllocationService;
    }

    @GetMapping("list/company/{id}")
    @Operation(summary = "List delivery deductions for a company.")
    public ApiPaginatedResponse<ApiAdvanceAllocation> listAdvanceAllocations(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid ApiPaginatedRequest request,
            @Valid @Parameter(description = "Company ID", required = true) @PathVariable("id") Long companyId,
            @Valid @Parameter(description = "Season filter") @RequestParam(value = "season", required = false) String season,
            @Valid @Parameter(description = "Farmer ID filter") @RequestParam(value = "farmerId", required = false) Long farmerId,
            @Valid @Parameter(description = "Collection point ID filter") @RequestParam(value = "collectionPointId", required = false) Long collectionPointId,
            @Valid @Parameter(description = "Delivery ID filter") @RequestParam(value = "stockOrderId", required = false) Long stockOrderId,
            @Valid @Parameter(description = "Allocation status filter") @RequestParam(value = "status", required = false) AdvanceAllocationStatus status)
            throws ApiException {

        return new ApiPaginatedResponse<>(advanceAllocationService.listAllocations(
                request,
                new AdvanceAllocationQueryRequest(companyId, season, farmerId, collectionPointId, stockOrderId, status),
                authUser));
    }

    @PostMapping("{id}/confirm")
    @Operation(summary = "Confirm a recorded delivery deduction.")
    public ApiResponse<ApiAdvanceAllocation> confirmAllocation(
            @AuthenticationPrincipal CustomUserDetails authUser,
            @Valid @Parameter(description = "Advance allocation ID", required = true) @PathVariable("id") Long id)
            throws ApiException {

        return new ApiResponse<>(advanceAllocationService.confirmAllocation(id, authUser));
    }
}
