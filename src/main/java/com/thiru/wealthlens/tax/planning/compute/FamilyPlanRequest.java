package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Optional;

/** One agreed family year and, optionally, the sales its people want compared (W-969). */
public record FamilyPlanRequest(@NotNull @Size(min = 2, max = 6) List<@NotBlank String> drafts,
        @AssertTrue(message = "Each adult must have agreed to their figures being shown with the others'") boolean everyAdultAgrees,
        @Size(min = 2, max = 6) List<@NotNull @Valid Sale> sales) {

    /** A single possible sale on one of the selected drafts. */
    public record Sale(@NotBlank String draftId, @NotNull @Valid SaleWhatIfRequest sale) {
    }

    List<Sale> salesToTry() {
        List<Sale> asked = Optional.ofNullable(sales).orElseGet(List::of);
        if (asked.stream().map(Sale::draftId).distinct().count() != asked.size()
                || asked.stream().anyMatch(sale -> !drafts.contains(sale.draftId()))) {
            throw new BadRequestException("Give at most one sale for each person and use only the drafts selected.");
        }
        return asked;
    }
}
