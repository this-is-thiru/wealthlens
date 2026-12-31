package com.thiru.wealthlens.tax.planning.assemble;

import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundAccount;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A draft's entries as one employer sees them on a day (W-454b1, D-1223): the employer deducts on its estimate of the
 * person's income under "Salaries" (2025 s.392(1); 1961 s.192(1)), so only that employment's pay, at the figures known
 * that day, and the salary-head and Chapter VIII facts it would be told, reach the computation.
 *
 * <p>Another employment keeps its place with no pay, so every entry's position still names the same employment, and the
 * entries naming it are dropped. Other heads are dropped: house property, other sources, gifts, business-trust units,
 * life-policy sums, the house-reinvestment entries, arrears shares and lump sums (whose employer the draft does not
 * record); a provident fund's taxable interest, other-sources income, is taken as nil. Chapter VIII claims stay as
 * entered, taken as declared to the employer; after its cut-off the estimate hands in the entries already cut to what is
 * evidenced (W-454d).
 *
 * <p>What the person told the employer on Form No. 122 brings the draft's own entries back (W-454b2, D-1225): another
 * employer's salary, every other employment's pay and entries; the arrears relief, the arrears shares; a house-property
 * loss or other-head income, the house properties (whose income, where they make one, is other-head income); other-head
 * income, the other heads and the fund's taxable interest. Capital gains are the assembler's.
 */
public final class EmployerView {

    private EmployerView() {
    }

    /**
     * @param entered the draft's entries
     * @param employment the employment's position in {@code entered.employments()}
     * @param changes what the employer reckoned its components at before each change became known
     * @param asOf the day the employer estimates on
     * @param told the particulars whose entries the view brings in; none for the employer's own salary alone
     */
    public static EnteredFacts of(EnteredFacts entered, int employment, List<EmployerYear.PayChange> changes, LocalDate asOf,
            Set<FurnishedParticular> told) {
        boolean others = told.contains(FurnishedParticular.OTHER_EMPLOYER_SALARY);
        boolean otherHeads = told.contains(FurnishedParticular.OTHER_HEAD_INCOME);
        boolean houses = otherHeads || told.contains(FurnishedParticular.HOUSE_PROPERTY_LOSS);
        return new EnteredFacts(employments(entered.employments(), employment, changes, asOf, others), entered.tenancies(),
                entered.leaveTravel(), entered.allowanceUses(), entered.disabledTransport(),
                named(entered.retirementPayments(), r -> r.employment(), employment, others),
                named(entered.accommodations(), a -> a.employment(), employment, others),
                named(entered.medicalTreatmentAbroad(), m -> m.employment(), employment, others),
                named(entered.vehicles(), v -> v.employment(), employment, others), named(entered.meals(), m -> m.employment(), employment, others),
                named(entered.gifts(), g -> g.employment(), employment, others), named(entered.loans(), l -> l.employment(), employment, others),
                named(entered.expenseBenefits(), e -> e.employment(), employment, others),
                named(entered.assetsLent(), a -> a.employment(), employment, others),
                named(entered.assetsTransferred(), a -> a.employment(), employment, others),
                named(entered.householdBenefits(), h -> h.employment(), employment, others),
                named(entered.childEducation(), c -> c.employment(), employment, others),
                named(entered.shareAllotments(), s -> s.employment(), employment, others),
                named(entered.employerContributions(), c -> c.employment(), employment, others), entered.retirementFundHistory(),
                named(entered.recognisedFundInterest(), r -> r.employment(), employment, others), entered.qualifyingPayments(),
                entered.lifeInsurancePolicies(), entered.healthPayments(), entered.disabledDependantSupport(),
                entered.specifiedDiseaseTreatment(), entered.educationLoanInterest(), entered.purposeLoanInterest(),
                entered.agniveerCorpusFund(), entered.rentDeclaration(), entered.donations(),
                houses ? entered.houseProperties() : List.of(), furnished(otherHeads, entered.otherSourceItems()),
                otherHeads ? entered.providentFundAccounts()
                        : entered.providentFundAccounts().stream().map(EmployerView::withoutTaxableInterest).toList(),
                furnished(otherHeads, entered.giftsReceived()), furnished(otherHeads, entered.businessTrustUnits()),
                furnished(otherHeads, entered.lifePolicyReceipts()), entered.claimedLifePolicies(), entered.absorptionOrder(),
                furnished(otherHeads, entered.houseReinvestments()),
                told.contains(FurnishedParticular.SALARY_ARREARS_RELIEF) ? entered.additionalSalaryShares() : List.of(),
                List.of(), furnished(otherHeads, entered.houseReinvestmentChargeBacks()),
                List.of(), furnished(otherHeads, entered.derivativeResults()), furnished(otherHeads, entered.incomeOfOthers()));
    }

    private static <T> List<T> furnished(boolean disclosed, List<T> entries) {
        return disclosed ? entries : List.of();
    }

    /** The employment's pay as the employer reckoned it on the day: its components summed. */
    public static Money salaryOf(EnteredFacts view, int employment) {
        return view.employments().get(employment).components().stream().map(SalaryComponent::annualAmount)
                .reduce(Money.ZERO, Money::plus);
    }

    /** The changes in effect on {@code asOf}: those known by then. */
    public static List<EmployerYear.PayChange> knownBy(List<EmployerYear.PayChange> changes, LocalDate asOf) {
        return changes.stream().filter(change -> !change.knownOn().isAfter(asOf)).toList();
    }

    private static List<Employment> employments(List<Employment> all, int chosen, List<EmployerYear.PayChange> changes,
            LocalDate asOf, boolean others) {
        Map<ComponentCode, Money> reckonedBefore = changes.stream().filter(change -> change.knownOn().isAfter(asOf))
                .sorted(Comparator.comparing(EmployerYear.PayChange::knownOn))
                .collect(Collectors.toMap(EmployerYear.PayChange::code, EmployerYear.PayChange::annualAmountBefore,
                        (earliest, later) -> earliest));
        return IntStream.range(0, all.size()).mapToObj(i -> {
            Employment employment = all.get(i);
            List<SalaryComponent> pay = i != chosen ? (others ? employment.components() : List.of())
                    : employment.components().stream()
                            .map(c -> new SalaryComponent(c.code(), reckonedBefore.getOrDefault(c.code(), c.annualAmount())))
                            .toList();
            return new Employment(pay, employment.termsIncludeDearnessAllowance(), employment.employerKind(),
                    employment.dearnessAllowanceCountsForRetirement(), employment.companyEmployer());
        }).toList();
    }

    private static <T> List<T> named(List<T> entries, ToIntFunction<T> employmentOf, int employment, boolean others) {
        return others ? entries : entries.stream().filter(entry -> employmentOf.applyAsInt(entry) == employment).toList();
    }

    private static ProvidentFundAccount withoutTaxableInterest(ProvidentFundAccount account) {
        return new ProvidentFundAccount(account.contributed(), account.employerContributes(), Money.ZERO);
    }
}
