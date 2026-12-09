package com.abelium.inatrace.components.advance;

import com.abelium.inatrace.db.entities.advance.AdvanceAllocationStatus;

/** Query filters for the company allocation list. */
public class AdvanceAllocationQueryRequest {

    public Long companyId;
    public String season;
    public Long farmerId;
    public Long collectionPointId;
    public Long stockOrderId;
    public AdvanceAllocationStatus status;

    public AdvanceAllocationQueryRequest() {
    }

    public AdvanceAllocationQueryRequest(Long companyId, String season, Long farmerId, Long collectionPointId,
                                         Long stockOrderId, AdvanceAllocationStatus status) {
        this.companyId = companyId;
        this.season = season;
        this.farmerId = farmerId;
        this.collectionPointId = collectionPointId;
        this.stockOrderId = stockOrderId;
        this.status = status;
    }
}
