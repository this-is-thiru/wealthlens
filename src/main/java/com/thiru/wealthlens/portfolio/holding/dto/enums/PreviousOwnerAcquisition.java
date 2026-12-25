package com.thiru.wealthlens.portfolio.holding.dto.enums;

import org.springframework.modulith.NamedInterface;

/**
 * How the previous owner acquired a share, stated as a fact with no tax meaning (W-582, D-1491 C1). Which routes clear
 * S.O. 5054(E) clause (b)(ix) is the tax side's rule data, never decided here.
 */
@NamedInterface(name = "gains", propagate = false)
public enum PreviousOwnerAcquisition {
    ON_EXCHANGE,
    ALLOTMENT,
    PREFERENTIAL_ISSUE,
    OFF_MARKET,
    WHILE_DELISTED,
    UNSTATED
}
