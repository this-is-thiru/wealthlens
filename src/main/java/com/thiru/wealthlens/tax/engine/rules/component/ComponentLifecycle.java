package com.thiru.wealthlens.tax.engine.rules.component;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import java.time.LocalDate;

/**
 * When a component existed and which tax years may use it.
 *
 * @param validity the years this component may be used in
 */
public record ComponentLifecycle(DateRange validity) {

    public ComponentLifecycle {
        if (validity == null) {
            throw new IllegalArgumentException("A component lifecycle must state its validity");
        }
    }

    /** A component in force from a date, with no end. */
    public static ComponentLifecycle openEndedFrom(LocalDate from) {
        return new ComponentLifecycle(DateRange.fromOnwards(from));
    }

    /**
     * Whether this component may be used in a given tax year: valid on any day of it, as a rule version or a declaration
     * is (W-489b). Pay under a component that starts or ends inside the year is pay of the days it lived.
     */
    public boolean isLiveIn(TaxYearId taxYear) {
        return validity.overlapsTaxYear(taxYear);
    }
}
