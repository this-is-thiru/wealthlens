package com.thiru.wealthlens.portfolio.holding.dto.enums;

import org.springframework.modulith.NamedInterface;

/** Whether the stated acquisition date is known or is its latest possible date. */
@NamedInterface(name = "gains", propagate = false)
public enum AcquisitionDateBound {
    EXACT,
    ON_OR_BEFORE
}
