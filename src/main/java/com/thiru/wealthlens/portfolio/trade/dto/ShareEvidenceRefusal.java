package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why the history stated for an unlisted share was not taken, beside the sentence (W-857). */
public record ShareEvidenceRefusal(Reason reason) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        NOT_ON_FILE,
        /** The entry is a move between brokers; the history belongs to the purchase or the credit behind it. */
        MOVED_BETWEEN_BROKERS,
        NOT_A_COMPANY_SHARE,
        /** The trade was removed, changed its holding or was made by a company event. */
        NOT_A_LIVE_TRADE,
        /** An offer is stated on an entry that is not a sale, or for another day than the sale's. */
        OFFER_DIFFERS_FROM_SALE,
        VALUE_ABOVE_SALE_PRICE,
        /** A history is stated on an entry that is not a purchase, or for another day than the purchase's. */
        HISTORY_DIFFERS_FROM_PURCHASE,
        /** The credit was removed or changed its holding, or an offer is stated on it. */
        NOT_A_LIVE_CREDIT,
        RECEIPT_DIFFERS_FROM_GIFT,
        OPENING_DAY_NOT_EXACT,
        /** Shares credited in this way take no history. */
        CREDIT_KIND_NOT_TAKEN,
        HISTORY_DIFFERS_FROM_CREDIT,
        /** Both the seller's offer and a history are given, or neither. */
        OFFER_OR_HISTORY,
        /** The offer is not valued on its own day, or was not listed later. */
        OFFER_DAYS_DO_NOT_FIT,
        /** A value and its day are given without choosing the market value, or are missing with it. */
        VALUE_DOES_NOT_FIT_CHOICE,
        /** Only one of the day of receipt and whether it was taxed is given. */
        RECEIPT_FACTS_MISSING,
        TAXED_ON_RECEIPT,
        RECEIVED_BEFORE_ACQUIRED
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new ShareEvidenceRefusal(reason));
    }
}
