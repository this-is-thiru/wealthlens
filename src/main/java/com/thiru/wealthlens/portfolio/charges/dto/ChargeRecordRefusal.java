package com.thiru.wealthlens.portfolio.charges.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why one trade's charges cannot be shown, beside the sentence (W-901). */
public record ChargeRecordRefusal(Reason reason) implements RefusalFacts {

    public enum Reason {
        /** No charges are on file for the trade: it was never priced, or the person has no such trade. */
        NO_CHARGES_RECORDED
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new ChargeRecordRefusal(reason));
    }
}
