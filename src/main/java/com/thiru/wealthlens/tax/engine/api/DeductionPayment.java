package com.thiru.wealthlens.tax.engine.api;

/** A payment compared across people even when their deductions come from different rows (W-969). */
public enum DeductionPayment {
    SCHEDULE_XV, HEALTH_FAMILY, HEALTH_PARENTS, OWN_NPS
}
