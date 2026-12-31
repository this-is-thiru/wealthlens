package com.thiru.wealthlens.tax.planning.compute;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * How much of a holding can be sold before the year's tax goes up, a rise under ₹10 not counted (W-959). Nothing of any sale is kept, and nothing here says to sell.
 *
 * @param revision the draft's revision the sales were tried on
 * @param soldOn the day of the sale
 * @param held the units that can be sold that day
 * @param units the most that one sale can take with neither it nor a smaller one raising the bill, in the regime the person stands in:
 *     every unit held, else whole units
 * @param before the year as it stands
 * @param sale the sale of {@code units}; empty where even one unit raises the bill
 * @param saleOfAll the sale of every unit held
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record UnitsBeforeTax(int revision, LocalDate soldOn, double held, double units, DraftWhatIf.Side before,
        Optional<SaleWhatIf.Sale> sale, SaleWhatIf.Sale saleOfAll, boolean coarse, Optional<String> says, List<String> notIncluded) {

    public UnitsBeforeTax {
        notIncluded = List.copyOf(notIncluded);
    }
}
