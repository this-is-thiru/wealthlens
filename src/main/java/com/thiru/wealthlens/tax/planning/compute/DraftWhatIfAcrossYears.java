package com.thiru.wealthlens.tax.planning.compute;

import java.util.List;
import java.util.Optional;

/**
 * A change tried on a draft's year and the next, over the tax of both (W-966); nothing of it is kept.
 *
 * @param revision the draft's revision the change was tried on
 * @param nextYear the next tax year, such as {@code 2027-28}
 * @param nextYearEstimated whether that year has no law of its own yet and was worked out on this year's
 * @param before both years without the change
 * @param after both years with it
 * @param inThisYear what the change does to this year's bill
 * @param inNextYear what it does to the next year's
 * @param overBoth the two added up; below nil where the change saves tax
 * @param leftOutOfNextYear what was entered this year and taken not to happen again, in words
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record DraftWhatIfAcrossYears(int revision, String nextYear, boolean nextYearEstimated, SaleAcrossYears.BothYears before,
        SaleAcrossYears.BothYears after, DraftWhatIf.Change inThisYear, DraftWhatIf.Change inNextYear, DraftWhatIf.Change overBoth,
        List<String> leftOutOfNextYear, boolean coarse, Optional<String> says, List<String> notIncluded) {

    public DraftWhatIfAcrossYears {
        leftOutOfNextYear = List.copyOf(leftOutOfNextYear);
        notIncluded = List.copyOf(notIncluded);
    }
}
