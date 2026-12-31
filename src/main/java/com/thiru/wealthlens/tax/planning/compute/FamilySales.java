package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Figures;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Person;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Sales;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Seller;
import com.thiru.wealthlens.tax.planning.workspace.DraftRefusal;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Compares the cost of raising the same amount even when the entered sales differ in size. */
@Component
@RequiredArgsConstructor
class FamilySales {
    static final String TOO_SMALL = "The sale value is too small to compare.";
    static final String TOO_FEW = "Fewer than two sales could be priced.";
    static final String SAME_COST = "It makes no difference who sells at these prices.";
    private final SaleWhatIfService sales;

    Sales compare(String email, List<FamilyPlanRequest.Sale> asked, List<Person> people, Money standing) {
        return rank(asked.stream().map(entry -> {
            Person person = people.stream().filter(candidate -> candidate.draftId().equals(entry.draftId())).findFirst().orElseThrow();
            return trySale(email, person, entry.sale(), standing);
        }).toList());
    }

    static Sales rank(List<Seller> tried) {
        List<Seller> choices = tried.stream().sorted(FamilySales::byCost).toList();
        if (choices.get(1).figures().isEmpty()) {
            return new Sales(choices, Optional.empty(), Optional.of(TOO_FEW));
        }
        Figures first = choices.getFirst().figures().orElseThrow();
        Figures next = choices.get(1).figures().orElseThrow();
        // Multiplying the difference in unit costs by the smaller value cancels that denominator.
        BigDecimal threshold = SaleYearReader.COUNTED_FROM.amountInRupees()
                .multiply(Money.max(first.saleValue(), next.saleValue()).amountInRupees());
        if (difference(next, first).compareTo(threshold) < 0) {
            return new Sales(choices, Optional.empty(), Optional.of(SAME_COST));
        }
        return new Sales(choices, Optional.of(choices.getFirst().person()), Optional.empty());
    }

    private Seller trySale(String email, Person person, SaleWhatIfRequest request, Money standing) {
        try {
            SaleWhatIf.Sale sale = sales.trySale(email, person.draftId(), request).sale();
            if (!sale.saleValue().isGreaterThan(Money.ZERO)) {
                return new Seller(person, Optional.empty(), Optional.of(TOO_SMALL));
            }
            Money change = sale.change().asItStands();
            return new Seller(person, Optional.of(new Figures(sale.saleValue(), sale.charges(), sale.chargesPriced(), change,
                    sale.leftInHand(), standing.plus(change))), Optional.empty());
        } catch (BadRequestException refused) {
            if (refused instanceof ExplainedRefusalException explained && explained.getFacts() instanceof DraftRefusal draft
                    && draft.reason() == DraftRefusal.Reason.NO_SUCH_DRAFT) {
                throw refused;
            }
            return new Seller(person, Optional.empty(), Optional.of(refused.getMessage()));
        }
    }

    private static int byCost(Seller left, Seller right) {
        if (left.figures().isEmpty() || right.figures().isEmpty()) {
            return Boolean.compare(left.figures().isEmpty(), right.figures().isEmpty());
        }
        return difference(left.figures().orElseThrow(), right.figures().orElseThrow()).signum();
    }

    /** Cross multiply to compare cost divided by value without rounding either quotient. */
    private static BigDecimal difference(Figures left, Figures right) {
        return left.cost().amountInRupees().multiply(right.saleValue().amountInRupees())
                .subtract(right.cost().amountInRupees().multiply(left.saleValue().amountInRupees()));
    }
}
