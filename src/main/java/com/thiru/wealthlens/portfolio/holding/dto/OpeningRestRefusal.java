package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why the rest of an opening position could not be kept beside the trades found for it, as facts beside the sentence (W-863).
 *
 * @param sharesFound the shares the trades add up to on the opening's day, where the counts are the reason
 * @param sharesStated the shares the opening states, with {@code sharesFound}
 */
public record OpeningRestRefusal(Reason reason, Optional<Double> sharesFound, Optional<Double> sharesStated) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        NO_OPENING,
        /** No trade dated before the opening waits. */
        NO_TRADE_WAITS,
        /** Two or more openings are of one day, so whose rest it is cannot be told. */
        SEVERAL_OPENINGS,
        /** The trades' files do not cover every day up to the opening. */
        DATES_NOT_COVERED,
        CORPORATE_ACTION_DUE,
        RESEMBLES_ENTERED_BY_HAND,
        NO_SHARES_FOUND,
        /** The trades explain the whole opening, so nothing of it is left. */
        NOTHING_LEFT,
        MORE_FOUND_THAN_STATED,
        /** The holding could not be worked out again with the trades in it. */
        HISTORY_NOT_WORKED_OUT
    }

    public static OpeningRestRefusal of(Reason reason) {
        return new OpeningRestRefusal(reason, Optional.empty(), Optional.empty());
    }

    public static ExplainedRefusalException ofShares(Reason reason, double found, double stated, String message) {
        return new ExplainedRefusalException(message, new OpeningRestRefusal(reason, Optional.of(found), Optional.of(stated)));
    }
}
