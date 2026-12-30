package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a recorded day's buys and sales were not set off against each other, as facts beside the sentence (W-886). */
public record SameDaySetOffRefusal(Reason reason) implements RefusalFacts {

    /** What stands in the way; a holding that cannot be worked out again gives an {@code EntryRefusal} instead. */
    public enum Reason {
        /** The person has no trade of the stock at the broker and exchange on that day. */
        NO_TRADE_THAT_DAY,
        /** The day holds an entry that is not a share bought or sold. */
        NOT_ONLY_SHARES_TRADED,
        /** A buyback or an open offer was open, so the sale may be into it. */
        BUYBACK_OPEN
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new SameDaySetOffRefusal(reason));
    }
}
