package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.components.advance.api.ApiAdvanceAllocation;
import com.abelium.inatrace.components.company.mappers.UserCustomerMapper;
import com.abelium.inatrace.components.user.mappers.UserMapper;
import com.abelium.inatrace.db.entities.advance.AdvanceAllocation;

/** Mapper for delivery allocations. */
public final class AdvanceAllocationMapper {

    private AdvanceAllocationMapper() {
        throw new IllegalStateException("Utility class");
    }

    public static ApiAdvanceAllocation toApiAdvanceAllocation(AdvanceAllocation entity) {

        if (entity == null) {
            return null;
        }

        ApiAdvanceAllocation api = new ApiAdvanceAllocation();
        api.setId(entity.getId());
        api.setAdvancePaymentId(entity.getAdvancePayment().getId());
        api.setSeason(entity.getAdvancePayment().getSeason());
        api.setFarmer(UserCustomerMapper.toApiUserCustomerBase(entity.getAdvancePayment().getFarmer()));
        api.setCollectionPoint(AdvancePaymentMapper.toApiFacility(entity.getAdvancePayment().getCollectionPoint()));
        api.setStockOrderId(entity.getStockOrder().getId());
        api.setPaymentId(entity.getPayment() != null ? entity.getPayment().getId() : null);
        api.setAmount(entity.getAmount());
        api.setCurrency(entity.getCurrency());
        api.setStatus(entity.getStatus());
        api.setRecordedBy(UserMapper.toSimpleApiUser(entity.getRecordedBy()));
        api.setRecordedAt(entity.getRecordedAt());
        api.setConfirmedBy(UserMapper.toSimpleApiUser(entity.getConfirmedBy()));
        api.setConfirmedAt(entity.getConfirmedAt());
        api.setReversalOfId(entity.getReversalOf() != null ? entity.getReversalOf().getId() : null);
        return api;
    }
}
