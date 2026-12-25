package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Whether a sold asset's fair market value may be taken as its cost of acquisition, and what is taken (2025 s.90(9)(a),
 * (10); 1961 s.55(2)(b)(i) and its proviso; W-088g8). The option is the taxpayer's, so a value entered is the election and
 * this decides only whether it can stand — it must be the value on the base date — and how far the cap brings it down.
 * The base date and the cap are the law's (the cap from Finance Act, 2020 s.28), so a change in either is a new version of
 * the row, not code.
 *
 * @param baseDate the one day a fair market value is taken for
 * @param capByStampDutyValue whether the value may not exceed the stamp-duty value on the base date, where one is available
 */
public record FairMarketValueOption(LocalDate baseDate, boolean capByStampDutyValue) implements RuleDefinition {

    public FairMarketValueOption {
        if (baseDate == null) {
            throw new IllegalArgumentException("A fair-market-value row must name the date the value is taken for");
        }
    }

    /** Whether a value for {@code valuedOn} is one this row lets stand: only a value on the base date itself. */
    public boolean isValuedOnBaseDate(LocalDate valuedOn) {
        return valuedOn.equals(baseDate);
    }

    /** The cost taken for {@code fairMarketValue}: the value, or the stamp-duty value where the row caps and it is lower. */
    public Money costOf(Money fairMarketValue, Optional<Money> stampDutyValue) {
        if (!capByStampDutyValue || stampDutyValue.isEmpty()) {
            return fairMarketValue;
        }
        return Money.min(fairMarketValue, stampDutyValue.get());
    }
}
