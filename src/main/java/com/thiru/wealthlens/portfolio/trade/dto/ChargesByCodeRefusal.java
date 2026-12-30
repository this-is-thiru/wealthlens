package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * Why a sale's charges could not be broken down by code, as facts beside the sentence (W-882).
 *
 * @param side whose charges are at fault: those its lots bore when bought, or its own; empty where the sale is
 * @param chargeCode the code at fault, where one is
 * @param enteredRupees what the codes entered add up to, where that is the reason; else empty
 * @param recordedRupees what they must add up to, where that is the reason; else empty
 */
public record ChargesByCodeRefusal(Reason reason, Optional<TransactionType> side, Optional<String> chargeCode, Optional<BigDecimal> enteredRupees,
        Optional<BigDecimal> recordedRupees) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        /** The user has no such sale. */
        SALE_NOT_ON_FILE,
        /** The broker's rate card gives the sale's charges. */
        PRICED_BY_RATE_CARD,
        /** Every charge of the sale has its codes, or it has none. */
        NOTHING_TO_BREAK_DOWN,
        CODE_NOT_KNOWN,
        /** An amount is below nil, or finer than a paisa. */
        AMOUNT_NOT_IN_PAISE,
        DOES_NOT_ADD_UP,
        /** Where the side was traded is not recorded, so whether STT was charged must be stated. */
        STT_NEEDED
    }

    public static ExplainedRefusalException ofSale(Reason reason, String message) {
        return new ExplainedRefusalException(message,
                new ChargesByCodeRefusal(reason, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException ofCode(Reason reason, TransactionType side, String chargeCode, String message) {
        return new ExplainedRefusalException(message,
                new ChargesByCodeRefusal(reason, Optional.of(side), Optional.of(chargeCode), Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException ofTotal(TransactionType side, BigDecimal entered, BigDecimal recorded, String message) {
        return new ExplainedRefusalException(message,
                new ChargesByCodeRefusal(Reason.DOES_NOT_ADD_UP, Optional.of(side), Optional.empty(), Optional.of(entered), Optional.of(recorded)));
    }
}
