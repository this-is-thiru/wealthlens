package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * The flat-rate tax on a year's capital gains alone (W-639), for a year held for capital gains only whose rates changed inside it.
 *
 * @param lines each group of gains with its rate, after losses
 * @param tax the sum of the lines' taxes; empty where {@code notWorkedOut} says why
 * @param shortTermLossLeft the year's short-term loss nothing took
 * @param longTermLossLeft the year's long-term loss nothing took
 * @param leavesOut what the figure does not count, to be shown beside it
 * @param notWorkedOut why there is no tax; empty where there is
 */
public record GainsTax(List<Line> lines, Optional<Money> tax, Money shortTermLossLeft, Money longTermLossLeft, String leavesOut,
        Optional<String> notWorkedOut) {

    static final String LEAVES_OUT = "Before surcharge and cess. Gains taxed at your slab rates, any unused basic exemption, the rebate and"
            + " losses of earlier years are not counted.";

    /**
     * One group of gains.
     *
     * @param gain what is left of it after losses
     * @param exempt how much of that is untaxed
     * @param rate the rate, such as {@code 12.5%}; empty where the gain is added to other income and taxed at slab rates
     * @param tax the tax at that rate; empty with it
     */
    public record Line(String name, Money gain, Money exempt, Optional<String> rate, Optional<Money> tax) {
    }
}
