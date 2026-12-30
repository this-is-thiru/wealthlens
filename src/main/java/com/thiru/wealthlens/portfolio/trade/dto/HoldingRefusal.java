package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a person's holding of one stock cannot be shown, beside the sentence (W-901). */
public record HoldingRefusal(Reason reason) implements RefusalFacts {

    public enum Reason {
        /** The person has no purchase on file of a stock with this code, whether or not the stock itself is on file. */
        STOCK_NOT_HELD
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new HoldingRefusal(reason));
    }
}
