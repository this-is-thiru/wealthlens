package com.thiru.wealthlens.portfolio.event.dto.enums;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;

public enum CorporateActionType {
    DIVIDEND,
    BONUS,
    STOCK_SPLIT,
    BUYBACK,
    RIGHTS_ISSUANCE,
    DEMERGER,
    MERGER,
    CONSOLIDATION_WITH_CASH,
    SCHEME_MERGER,
    SEGREGATED_PORTFOLIO,
    RIGHTS_ENTITLEMENT,
    RIGHTS_ENTITLEMENT_LAPSE,
    PARTLY_PAID_CALL,
    BOND_FACE_VALUE_REDUCTION,
    NAME_OR_SYMBOL_CHANGE,
    ISIN_CHANGE;

    @JsonIgnore
    public static final List<CorporateActionType> FILTERABLE_CORPORATE_ACTIONS = filterableCorporateActions();

    /** The actions that make a trade inside their window pend (W-540f, T1): only a buyback for now; an open offer or a delisting arrives as a value. */
    @JsonIgnore
    public static final List<CorporateActionType> TENDER_ACTIONS = List.of(BUYBACK);

    /** The actions that convert one instrument into another, at a ratio and a cost share carried by their typed legs (W-540i1). */
    @JsonIgnore
    public static final List<CorporateActionType> CONVERSION_ACTIONS =
            List.of(MERGER, CONSOLIDATION_WITH_CASH, SCHEME_MERGER, SEGREGATED_PORTFOLIO,
                    RIGHTS_ENTITLEMENT, PARTLY_PAID_CALL);

    @JsonIgnore
    private static List<CorporateActionType> filterableCorporateActions() {
        // Only actions perform can apply hold a trade (W-316): a rights issue or buyback is recorded, not applied, so holding
        // a trade for one held it for good and stopped the quarter's run at it
        return List.of(BONUS, STOCK_SPLIT, DEMERGER, MERGER, CONSOLIDATION_WITH_CASH, SCHEME_MERGER, SEGREGATED_PORTFOLIO,
                RIGHTS_ENTITLEMENT, RIGHTS_ENTITLEMENT_LAPSE, PARTLY_PAID_CALL, BOND_FACE_VALUE_REDUCTION);
    }
}
