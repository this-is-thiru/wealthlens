package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import java.util.List;
import java.util.Optional;

/**
 * The flat-rate tax on a year's gains, band by band (W-639).
 *
 * @param lines each band holding a gain once losses are set off, in the row's order; none where the tax is not worked out
 * @param shortTermLossLeft the short-term loss no band took
 * @param longTermLossLeft the long-term loss no long-term band took
 * @param notWorkedOut the sale whose tax a rate cannot state, in words; empty where every sale has its band
 */
public record GainsTaxByDate(List<Line> lines, Money shortTermLossLeft, Money longTermLossLeft, Optional<String> notWorkedOut) {

    public GainsTaxByDate {
        lines = List.copyOf(lines);
    }

    /** One band: its gain after losses, how much of that is untaxed, and the tax on the rest; no rate or tax at slab rates. */
    public record Line(String name, Money gain, Money exempt, Optional<Rate> rate, Optional<Money> tax) {
    }
}
