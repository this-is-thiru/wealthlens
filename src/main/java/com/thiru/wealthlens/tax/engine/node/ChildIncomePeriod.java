package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.rules.definition.AgeOfMajority;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import java.time.LocalDate;
import java.util.Optional;

/** The same boundary applies when carrying a receipt forward and when computing the parent's income. */
public record ChildIncomePeriod(LocalDate adultFrom, TemporalContext year) {
    public static ChildIncomePeriod of(RuleRow row, TemporalContext year, LocalDate born) {
        AgeOfMajority age = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, year).definition(),
                AgeOfMajority.class, row.id());
        return new ChildIncomePeriod(age.attainedOn(born), year);
    }

    public boolean isAdultsIncome(Optional<LocalDate> receivedOn) {
        return !adultFrom.isAfter(year.taxYearStart()) || (!adultFrom.isAfter(year.taxYearEnd())
                && receivedOn.filter(day -> !day.isBefore(adultFrom)).isPresent());
    }

    void requireMinor(Optional<LocalDate> receivedOn) {
        if (isAdultsIncome(receivedOn)) {
            throw new IllegalArgumentException("This child became an adult on " + adultFrom
                    + ". Leave out income received on or after that day.");
        }
        if (!adultFrom.isAfter(year.taxYearEnd()) && receivedOn.isEmpty()) {
            throw new IllegalArgumentException("This child becomes an adult on " + adultFrom
                    + ". Give the date the child received this income.");
        }
    }
}
