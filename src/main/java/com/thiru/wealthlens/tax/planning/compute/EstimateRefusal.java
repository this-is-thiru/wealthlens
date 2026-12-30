package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Why an employer's tax was not estimated, as facts beside the sentence (W-899).
 *
 * @param firstDay the first day an estimate can be of, where the day asked for is outside the draft's tax year
 * @param lastDay the last such day
 */
public record EstimateRefusal(Reason reason, Optional<LocalDate> firstDay, Optional<LocalDate> lastDay) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** The draft holds no employment with this id. */
        NO_SUCH_EMPLOYMENT,
        DAY_OUTSIDE_TAX_YEAR
    }

    static ExplainedRefusalException noSuchEmployment(String employmentId) {
        return new ExplainedRefusalException("The draft has no employment " + employmentId,
                new EstimateRefusal(Reason.NO_SUCH_EMPLOYMENT, Optional.empty(), Optional.empty()));
    }

    static ExplainedRefusalException dayOutside(TaxYearId year) {
        return new ExplainedRefusalException("asOf must fall in the draft's tax year, " + year.startsOn() + " to " + year.endsOn(),
                new EstimateRefusal(Reason.DAY_OUTSIDE_TAX_YEAR, Optional.of(year.startsOn()), Optional.of(year.endsOn())));
    }
}
