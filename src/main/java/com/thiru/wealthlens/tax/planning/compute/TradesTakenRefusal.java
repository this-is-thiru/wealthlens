package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a taxpayer's gains and holdings cannot be read, as a fact beside the sentence (W-817). */
public record TradesTakenRefusal(Reason reason) implements RefusalFacts {

    /** Why no trade of the portfolio is this taxpayer's. */
    public enum Reason {
        /** The taxpayer names no account holder, so none of the trades is theirs. */
        TAKES_NO_TRADES
    }

    static ExplainedRefusalException noHolder() {
        return new ExplainedRefusalException("This profile names no account holder; name one of GET /api/v1/me/portfolio/account-holders",
                new TradesTakenRefusal(Reason.TAKES_NO_TRADES));
    }
}
