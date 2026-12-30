package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertyExpense;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.modulith.NamedInterface;

/**
 * The previous owner of a property its seller received by gift, will or inheritance, entered with the sale (W-226): the
 * last owner who acquired it other than by such a mode (2025 s.73(2)(a); 1961 s.49(1) Explanation) — for a plot a
 * grandfather bought and a father left by will, the grandfather. Stored as entered; whether that owner's cost, date and
 * improvements are the seller's for the tax is the tax side's rule data, never decided here.
 *
 * @param acquiredOn the date the previous owner acquired the property
 * @param costRupees what the previous owner paid for it, above nil; left out where it cannot be ascertained (W-453a)
 * @param fairMarketValueRupees the property's fair market value on {@code acquiredOn}, above nil; given only where the
 *     cost is left out — whether it stands for the cost is the tax side's rule data (2025 s.90(11); 1961 s.55(3))
 * @param acquisitionExpenses the previous owner's expenses on acquiring it, keyed by
 *     {@link PropertyExpense} name; may be empty
 * @param improvements the previous owner's capital spending on additions or alterations, each dated within their
 *     ownership; may be empty
 */
@NamedInterface(name = "gains", propagate = false)
public record PropertyPreviousOwner(@NotNull @EntryDate LocalDate acquiredOn, @Positive @AmountLimit Double costRupees,
        @Positive @AmountLimit Double fairMarketValueRupees, @NotNull Map<String, @AmountLimit Double> acquisitionExpenses, @NotNull @Valid List<PropertyImprovement> improvements) {
}
