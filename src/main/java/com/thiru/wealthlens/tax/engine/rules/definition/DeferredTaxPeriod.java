package com.thiru.wealthlens.tax.engine.rules.definition;

import org.springframework.modulith.NamedInterface;

/**
 * How long the tax on shares an eligible start-up allots is deferred, and the days within which it is then paid (2025
 * s.289(3), s.392(3); 1961 s.156(2), s.192(1C); W-462): the period counted in months after the end of the tax year the
 * shares were allotted in, so each year's row states its own law as data.
 *
 * @param monthsAfterTaxYearEnd the months after the tax year's end at which the deferral lapses
 * @param daysToPay the days after the deferral ends within which the tax is paid
 */
@NamedInterface("input")
public record DeferredTaxPeriod(int monthsAfterTaxYearEnd, int daysToPay) implements RuleDefinition {

    public DeferredTaxPeriod {
        if (monthsAfterTaxYearEnd <= 0 || daysToPay < 0) {
            throw new IllegalArgumentException("A deferral names a positive number of months and days to pay of nil or more, not "
                    + monthsAfterTaxYearEnd + " and " + daysToPay);
        }
    }
}
