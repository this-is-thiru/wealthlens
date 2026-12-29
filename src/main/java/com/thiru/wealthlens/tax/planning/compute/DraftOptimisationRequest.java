package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.AllocationSpace;
import com.thiru.wealthlens.tax.engine.api.PayChangeRefusal;
import com.thiru.wealthlens.tax.engine.api.ProvidentFundTerms;
import com.thiru.wealthlens.tax.engine.input.EmployerFund;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import jakarta.validation.constraints.NotNull;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the user lets the optimiser change on a draft (W-238b; {@code 03-advisory.md} A2.1, A2.2): the components the
 * employer will let move, the one that funds them, and the least cash after tax the user accepts.
 *
 * @param movable the codes of the components that may move
 * @param movableFunds the {@code EmployerFund} names of the employer contributions that may move; none when absent
 *     (W-238c)
 * @param contributions the codes of the employee's own contributions that may rise above what is entered, paid from
 *     take-home; none when absent (W-238k)
 * @param residual the code of the taxable component that funds every move
 * @param cashFloor the least cash take-home after tax, in rupees
 * @param verificationBreadth how many components the exhaustive check covers; the setting when absent
 * @param providentFund how the provident fund moves with basic (W-238i, W-238j); each share following basic, the base
 *     not stated, when absent
 */
public record DraftOptimisationRequest(@NotNull List<String> movable, Optional<List<String>> movableFunds,
        Optional<List<String>> contributions, @NotNull String residual, @NotNull String cashFloor, Optional<Integer> verificationBreadth,
        Optional<DraftProvidentFundTerms> providentFund) {

    /** A missing required field is left null for validation to name, which runs after the body is read (W-396a). */
    public DraftOptimisationRequest {
        movable = movable == null ? null : List.copyOf(movable);
        movableFunds = movableFunds == null ? Optional.empty() : movableFunds.map(List::copyOf);
        contributions = contributions == null ? Optional.empty() : contributions.map(List::copyOf);
        if (verificationBreadth == null) {
            verificationBreadth = Optional.empty();
        }
        if (providentFund == null) {
            providentFund = Optional.empty();
        }
    }

    /** The provident fund terms, each share following basic where the request does not say otherwise (W-238i). */
    ProvidentFundTerms providentFundTerms() {
        return providentFund.map(DraftProvidentFundTerms::toTerms).orElse(ProvidentFundTerms.FOLLOW_BASIC);
    }

    /** What may move, as the engine's (W-238k C6a). */
    AllocationSpace.Moves moves() {
        return new AllocationSpace.Moves(movable.stream().map(ComponentCode::new).collect(Collectors.toUnmodifiableSet()),
                movableFundNames(), contributions.orElse(List.of()).stream().map(ComponentCode::new)
                        .collect(Collectors.toUnmodifiableSet()));
    }

    /**
     * The funds named, as the engine's.
     *
     * @throws BadRequestException if a name is not a fund
     */
    Set<EmployerFund> movableFundNames() {
        return movableFunds.orElse(List.of()).stream().map(DraftOptimisationRequest::fund)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static EmployerFund fund(String name) {
        return Arrays.stream(EmployerFund.values()).filter(fund -> fund.name().equals(name)).findFirst()
                .orElseThrow(() -> PayChangeRefusal.naming(PayChangeRefusal.Reason.NOT_KNOWN, name,
                        "movableFunds names no fund \"" + name + "\"; the funds are "
                        + Arrays.toString(EmployerFund.values())));
    }

    ComponentCode residualCode() {
        return new ComponentCode(residual);
    }

    /**
     * The floor as money.
     *
     * @throws BadRequestException if it is not an amount in rupees
     */
    Money cashFloorRupees() {
        try {
            return Money.of(cashFloor);
        } catch (NumberFormatException notAnAmount) {
            throw PayChangeRefusal.of(PayChangeRefusal.Reason.CASH_FLOOR_NOT_AN_AMOUNT,
                    "cashFloor must be an amount in rupees, such as \"0\", not \"" + cashFloor + "\"");
        }
    }
}
