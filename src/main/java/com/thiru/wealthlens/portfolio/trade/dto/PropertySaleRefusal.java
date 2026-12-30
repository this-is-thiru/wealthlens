package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertySaleRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a property sale could not be recorded or removed, beside the sentence (W-841). */
public record PropertySaleRefusal(PropertySaleRefusalReason reason) implements RefusalFacts {

    public static ExplainedRefusalException of(PropertySaleRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new PropertySaleRefusal(reason));
    }
}
