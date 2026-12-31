package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.DeductionPayment;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Each comparison starts from the same family bills and changes only one person's year (W-969). */
public record FamilyPlan(String taxYear, Money billAsItStands, Money billCheapest, List<Payment> payments, Optional<Sales> sales,
        List<String> notIncluded) {
    public FamilyPlan {
        payments = List.copyOf(payments);
        notIncluded = List.copyOf(notIncluded);
    }

    /** Identifies a choice even where names coincide. */
    public record Person(String draftId, String name) {
    }

    /** A living parent the people in a comparison of parents' cover share. */
    public record Parent(String name, LocalDate dateOfBirth) {
    }

    /**
     * The same amount tried for each payer, cheapest family bill first.
     *
     * @param plainName what a page calls the deduction
     * @param parents for parents' cover, those every payer shares; empty for any other payment
     */
    public record Payment(DeductionPayment payment, String plainName, List<Parent> parents, Money amount, List<Payer> choices,
            Optional<Person> best, Optional<String> says) {
        public Payment {
            parents = List.copyOf(parents);
            choices = List.copyOf(choices);
        }
    }

    /** Savings are measured against the corresponding family bill before payment. */
    public record Payer(Person person, DraftWhatIf.Side after, Money billAsItStands, Money savedAsItStands, Money billCheapest,
            Money savedCheapest) {
    }

    /** Least cost per rupee first, with refusals last. */
    public record Sales(List<Seller> choices, Optional<Person> best, Optional<String> says) {
        public Sales {
            choices = List.copyOf(choices);
        }
    }

    /** A sale either has figures or carries the original refusal. */
    public record Seller(Person person, Optional<Figures> figures, Optional<String> refusal) {
    }

    /** Change in tax and the family bill use the regimes people stand in, as does cash left in hand. */
    public record Figures(Money saleValue, Money charges, boolean chargesPriced, Money changeInTax, Money leftInHand, Money billAsItStands) {
        Money cost() {
            return saleValue.minus(leftInHand);
        }
    }
}
