package com.thiru.wealthlens.portfolio.charges.dto.enums;

/** Why a reconciliation row has no difference (W-921). */
public enum NotComparedReason {
    /** The engine could not fully price the trade; the row's resolution says why. */
    CHARGES_NOT_WORKED_OUT,
    /** The trade is no longer on file. */
    TRADE_NOT_ON_FILE,
    /** Nobody entered a charge for the trade. */
    NO_CHARGE_ENTERED
}
