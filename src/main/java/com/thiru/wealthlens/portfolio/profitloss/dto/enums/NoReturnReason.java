package com.thiru.wealthlens.portfolio.profitloss.dto.enums;

/** Why no yearly return could be worked out, beside the sentence (W-848). */
public enum NoReturnReason {
    /** Fewer than two sums of money are counted, the value of what is held among them. */
    TOO_FEW_CASH_FLOWS,
    /** Every sum went in, or every sum came out. */
    ONE_WAY_CASH_FLOWS,
    /** No yearly rate fits: all on one day, or a loss too steep to say by the year. */
    NO_RATE_FOUND
}
