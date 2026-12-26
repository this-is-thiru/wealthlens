package com.thiru.wealthlens.tax.engine.api;

import java.util.List;

/**
 * What a draft of one tax year may choose among, as the year's pack states it, so that a front end keeps no list of its own (W-706).
 *
 * @param taxYearStart the calendar year the tax year starts in, as the workspace routes name it
 * @param label the tax year as written, e.g. {@code 2025-26}
 * @param regimes the regimes the year offers, by code
 * @param returnKinds the kinds of return the year's forms serve, by code, those answering a notice among them
 * @param filing when the year's return may be furnished (W-761)
 */
public record TaxYearChoices(int taxYearStart, String label, List<OfferedRegime> regimes, List<String> returnKinds,
        FilingDates filing) {

    public TaxYearChoices {
        regimes = List.copyOf(regimes);
        returnKinds = List.copyOf(returnKinds);
    }

    /** A regime by the name a user sees; {@code standard} where it applies to a person who chooses nothing. */
    public record OfferedRegime(String code, String displayName, boolean standard) {
    }
}
