package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.Optional;

/**
 * An option for a regime exercised in an earlier year that had business income, as the person's returns or forms state it (2025
 * s.202(4)(a); 1961 s.115BAC(6)(i); W-082e). An option exercised without business income is not entered: it is for its own year
 * only (2025 s.202(4)(b)). What it means this year is the pack's binding to say, never this record's.
 *
 * @param chosenFor the tax year the option was exercised for
 * @param withdrawnFor the later tax year it was withdrawn for; empty where it never was
 */
public record ExercisedRegimeOption(TaxYearId chosenFor, Optional<TaxYearId> withdrawnFor) {

    public ExercisedRegimeOption {
        if (chosenFor == null || withdrawnFor == null) {
            throw new IllegalArgumentException("A regime chosen in an earlier year needs that year, and an empty withdrawal where"
                    + " it was never withdrawn");
        }
        if (withdrawnFor.filter(year -> year.startYear() <= chosenFor.startYear()).isPresent()) {
            throw new IllegalArgumentException("A regime chosen for " + chosenFor.label() + " can be withdrawn only for a later year,"
                    + " but the withdrawal entered is for " + withdrawnFor.get().label());
        }
    }

    /** The last year this option was acted on. */
    public TaxYearId lastActedFor() {
        return withdrawnFor.orElse(chosenFor);
    }
}
