package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why an answer to a waiting trade was not taken, as facts beside the sentence (W-856).
 *
 * @param answerFirst the waiting trade to answer before this one; empty for the other reasons
 * @param mostShares the shares the sale tendered, where more were said to be accepted; else empty
 */
public record PendingAnswerRefusal(Reason reason, Optional<String> answerFirst, Optional<Double> mostShares) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        /** The user has no such waiting trade, or group of them. */
        NOT_ON_FILE,
        /** Something is corrected in an answer that records the trade as it is, or does not record it. */
        CORRECTIONS_NOT_EXPECTED,
        /** Accepted shares are given in an answer that is not of a buyback. */
        ACCEPTED_SHARES_NOT_EXPECTED,
        /** No company event has the id given. */
        EVENT_NOT_ON_FILE,
        /** The trade, or one of its group, was answered before in another way. */
        ALREADY_ANSWERED,
        /** An earlier trade of the same stock, broker and person waits for its own answer. */
        WAITS_BEHIND_EARLIER,
        /** The stock is not on file yet. */
        STOCK_NOT_KNOWN,
        /** Corrected, but nothing to correct is given. */
        NOTHING_CORRECTED,
        QUANTITY_NOT_ABOVE_NIL,
        PRICE_BELOW_NIL,
        /** A group's trades are corrected one by one. */
        CORRECTED_ONE_BY_ONE,
        /** The rest of the opening position is kept on one trade dated before it. */
        NOT_BEFORE_THE_OPENING,
        ACCEPTED_SHARES_MISSING,
        MORE_ACCEPTED_THAN_TENDERED,
        /** The group has no sale a company could have bought back. */
        NO_SALE_TENDERED,
        /** The sale's day is in no buyback's window. */
        NOT_IN_A_BUYBACK,
        /** The buyback on file has no price that can be read. */
        BUYBACK_PRICE_MISSING,
        /** The sale is a buyback the company's event is not on file for. */
        BUYBACK_NOT_ON_FILE,
        /** Shares credited without a trade are taken as the file states them. */
        CREDIT_TAKEN_AS_STATED,
        /** Fewer shares are held than the trade sells. */
        SALE_SHORT_OF_SHARES
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new PendingAnswerRefusal(reason, Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException waitsBehind(Optional<String> earlier, String message) {
        return new ExplainedRefusalException(message, new PendingAnswerRefusal(Reason.WAITS_BEHIND_EARLIER, earlier, Optional.empty()));
    }

    public static ExplainedRefusalException moreThanTendered(double tendered, String message) {
        return new ExplainedRefusalException(message,
                new PendingAnswerRefusal(Reason.MORE_ACCEPTED_THAN_TENDERED, Optional.empty(), Optional.of(tendered)));
    }
}
