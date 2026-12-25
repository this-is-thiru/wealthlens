package com.thiru.wealthlens.portfolio.holding.dto.enums;

import java.util.Optional;

/**
 * Why a security moved, as a depository states it (W-540h1): the standardised off-market reason code (mandatory since
 * 2019-08-03; W-540.md §A9, 4 own account, 92 gift, 89 family, 95 ESOP), carried beside whether {@code portfolio} records that
 * reason yet. The reason travels as a fact; what cost and holding period each carries is the tax side's rule data by year.
 */
public enum MovementReasonCode {

    /**
     * Shares credited by an initial public offering. A primary-market allotment, not an off-market transfer, so the depository
     * list gives it no code.
     */
    IPO_CREDIT(null, true),
    /** Shares credited under an employee share option plan, the fair market value on exercise stated as the cost (code 95). */
    ESOP_CREDIT(95, true),
    /** Shares moved between two accounts of the same holder, which the depository calls a transfer (code 4; W-525). */
    OWN_ACCOUNT_TRANSFER(4, false),
    /** Shares received as a gift (code 92; W-526). */
    GIFT(92, true),
    /** Shares received from a family member (code 89; W-526). */
    FAMILY_TRANSFER(89, true),
    /** A holding stated as of the movement date, independent of any depository transfer. */
    OPENING_POSITION(null, true);

    private final Integer depositoryCode;
    private final boolean accepted;

    MovementReasonCode(Integer depositoryCode, boolean accepted) {
        this.depositoryCode = depositoryCode;
        this.accepted = accepted;
    }

    /** The depository's numeric code, or empty where the depository list gives this reason none. */
    public Optional<Integer> depositoryCode() {
        return Optional.ofNullable(depositoryCode);
    }

    /** Whether {@code portfolio} records this reason today; a reason that is not accepted is refused naming its own item. */
    public boolean isAccepted() {
        return accepted;
    }
}
