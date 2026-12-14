package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.components.advance.api.ApiAdvanceAdjustment;
import com.abelium.inatrace.components.advance.api.ApiAdvancePayment;
import com.abelium.inatrace.components.common.CommonApiTools;
import com.abelium.inatrace.components.company.mappers.CompanyMapper;
import com.abelium.inatrace.components.company.mappers.UserCustomerMapper;
import com.abelium.inatrace.components.facility.api.ApiFacility;
import com.abelium.inatrace.components.facility.api.ApiFacilityLocation;
import com.abelium.inatrace.components.user.mappers.UserMapper;
import com.abelium.inatrace.db.entities.advance.AdvanceAdjustment;
import com.abelium.inatrace.db.entities.advance.AdvancePayment;
import com.abelium.inatrace.db.entities.facility.Facility;

import java.math.BigDecimal;
import java.util.List;

/** Mapper for the farmer advance ledger. */
public final class AdvancePaymentMapper {

    private AdvancePaymentMapper() {
        throw new IllegalStateException("Utility class");
    }

    public static ApiAdvancePayment toApiAdvancePayment(AdvancePayment entity, BigDecimal deductedAmount,
                                                        BigDecimal adjustedAmount, List<AdvanceAdjustment> adjustments,
                                                        Long userId) {

        if (entity == null) {
            return null;
        }

        ApiAdvancePayment api = new ApiAdvancePayment();
        api.setId(entity.getId());
        api.setUpdatedTimestamp(entity.getUpdateTimestamp());
        api.setPayingCompany(CompanyMapper.toApiCompanyBase(entity.getPayingCompany()));
        api.setFarmer(UserCustomerMapper.toApiUserCustomerBase(entity.getFarmer()));
        api.setCollectionPoint(toApiFacility(entity.getCollectionPoint()));
        api.setSeason(entity.getSeason());
        api.setPaymentMethod(entity.getPaymentMethod());
        api.setAmount(entity.getAmount());
        api.setCurrency(entity.getCurrency());
        api.setAdvanceDate(entity.getAdvanceDate());
        api.setRecordedBy(UserMapper.toSimpleApiUser(entity.getRecordedBy()));
        api.setRecordedAt(entity.getRecordedAt());
        api.setReceiptNumber(entity.getReceiptNumber());
        api.setReceiptDocument(entity.getReceiptDocument() != null
                ? CommonApiTools.toApiDocument(entity.getReceiptDocument(), userId) : null);
        api.setReceiptUploadedAt(entity.getReceiptUploadedAt());
        api.setStatus(entity.getStatus());
        api.setConfirmedBy(UserMapper.toSimpleApiUser(entity.getConfirmedBy()));
        api.setConfirmedByCompany(CompanyMapper.toApiCompanyBase(entity.getConfirmedByCompany()));
        api.setConfirmedAt(entity.getConfirmedAt());

        BigDecimal deducted = deductedAmount != null ? deductedAmount : BigDecimal.ZERO;
        BigDecimal adjusted = adjustedAmount != null ? adjustedAmount : BigDecimal.ZERO;
        api.setDeductedAmount(deducted);
        api.setAdjustedAmount(adjusted);
        api.setOpenAmount(entity.getAmount().subtract(deducted).add(adjusted));

        if (adjustments != null) {
            api.setAdjustments(adjustments.stream().map(AdvancePaymentMapper::toApiAdvanceAdjustment).toList());
        }

        return api;
    }

    public static ApiAdvanceAdjustment toApiAdvanceAdjustment(AdvanceAdjustment entity) {

        if (entity == null) {
            return null;
        }

        ApiAdvanceAdjustment api = new ApiAdvanceAdjustment();
        api.setId(entity.getId());
        api.setAdvancePaymentId(entity.getAdvancePayment().getId());
        api.setAllocationId(entity.getAllocation() != null ? entity.getAllocation().getId() : null);
        api.setAmount(entity.getAmount());
        api.setType(entity.getType());
        api.setReason(entity.getReason());
        api.setStatus(entity.getStatus());
        api.setRecordedBy(UserMapper.toSimpleApiUser(entity.getRecordedBy()));
        api.setRecordedAt(entity.getRecordedAt());
        api.setApprovedBy(UserMapper.toSimpleApiUser(entity.getApprovedBy()));
        api.setApprovedAt(entity.getApprovedAt());
        return api;
    }

    /**
     * FacilityMapper.toApiFacilityBase assumes a location and a translation. An advance
     * only needs the stable id/name/company context, so this mapper avoids that coupling.
     */
    private static ApiFacility toApiFacility(Facility entity) {

        if (entity == null) {
            return null;
        }

        ApiFacility api = new ApiFacility();
        api.setId(entity.getId());
        api.setName(entity.getName());
        api.setIsCollectionFacility(entity.getIsCollectionFacility());
        api.setDeactivated(entity.getIsDeactivated());
        api.setCompany(CompanyMapper.toApiCompanyBase(entity.getCompany()));

        if (entity.getFacilityLocation() != null) {
            ApiFacilityLocation location = new ApiFacilityLocation();
            location.setLatitude(entity.getFacilityLocation().getLatitude());
            location.setLongitude(entity.getFacilityLocation().getLongitude());
            api.setFacilityLocation(location);
        }

        return api;
    }
}
