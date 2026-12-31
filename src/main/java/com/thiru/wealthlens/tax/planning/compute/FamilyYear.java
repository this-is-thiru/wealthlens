package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.portfolio.GiftedSaleIncome;
import java.util.List;
import java.util.Optional;

/**
 * One tax year of several people side by side (W-967). Each is taxed alone; only the bills are added up.
 *
 * @param taxYear the year, such as {@code 2026-27}
 * @param people in the order asked
 * @param billAsItStands every bill together, each in the regime its person stands in now
 * @param billCheapest every bill together, each in the regime that costs its person least
 * @param notIncluded what the figures do not take into account
 */
public record FamilyYear(String taxYear, List<Person> people, Money billAsItStands, Money billCheapest, List<String> notIncluded) {

    public FamilyYear {
        people = List.copyOf(people);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One person's year and what it leaves unused.
     *
     * @param revision the draft's revision
     * @param year the year's figures
     * @param taxFreeGains the capital gains that would still bear no tax
     * @param losses the capital losses left for later years
     * @param deductions what entering more would add to the deductions, and what each is worth in tax
     * @param giftedSales the year's sales of shares this person gave or was given, and whose income each is (W-968)
     * @param incomeOfOthers receipts included here and any warning about which parent entered them
     * @param coarse whether any onboarding step is still unanswered
     * @param says while coarse, the year's sentence saying so
     */
    public record Person(String draftId, String profileId, String name, int revision, DraftWhatIf.Side year, List<UnusedGain> taxFreeGains,
            List<LossesToCarry.Loss> losses, List<DraftCompleteness.Item> deductions, List<GiftedSaleIncome> giftedSales,
            List<IncludedIncome> incomeOfOthers, boolean coarse, Optional<String> says) {

        public Person {
            taxFreeGains = List.copyOf(taxFreeGains);
            losses = List.copyOf(losses);
            deductions = List.copyOf(deductions);
            giftedSales = List.copyOf(giftedSales);
            incomeOfOthers = List.copyOf(incomeOfOthers);
        }
    }

    /** A receipt before tax, with the child's name only where a child received it. */
    public record IncludedIncome(IncomeOfAnother.Relation relation, Optional<String> childName, Money amount, Optional<String> says) {
    }

    /**
     * A kind of gain whose first part bears no tax.
     *
     * @param rule the row that charges it
     * @param plainName what a page calls that row
     * @param limit the gain of a year that bears no tax
     * @param left what of it is still unused
     */
    public record UnusedGain(String rule, String plainName, Money limit, Money left) {
    }
}
