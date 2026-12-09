package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.db.entities.advance.AdvancePaymentStatus;

/** Query filters for the company advance list. */
public class AdvancePaymentQueryRequest {

    public Long companyId;
    public String season;
    public Long farmerId;
    public Long collectionPointId;
    public AdvancePaymentStatus status;

    public AdvancePaymentQueryRequest() {
    }

    public AdvancePaymentQueryRequest(Long companyId, String season, Long farmerId, Long collectionPointId,
                                      AdvancePaymentStatus status) {
        this.companyId = companyId;
        this.season = season;
        this.farmerId = farmerId;
        this.collectionPointId = collectionPointId;
        this.status = status;
    }
}
