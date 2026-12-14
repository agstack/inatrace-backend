package com.abelium.inatrace.components.facility.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Request for the company-configured order of the facility cards shown in Processing.
 * The list is ordered from first to last. An empty list clears the configuration and
 * falls back to the default category/name order.
 */
public class ApiFacilityOrderRequest {

	@Schema(description = "Facility IDs in display order; an empty list clears the configuration")
	@NotNull
	private List<Long> facilityIds;

	public List<Long> getFacilityIds() {
		return facilityIds;
	}

	public void setFacilityIds(List<Long> facilityIds) {
		this.facilityIds = facilityIds;
	}
}
