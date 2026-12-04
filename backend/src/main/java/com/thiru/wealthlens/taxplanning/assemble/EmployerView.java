package com.thiru.wealthlens.taxplanning.assemble;

import com.thiru.wealthlens.taxengine.input.Employment;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.input.ProvidentFundAccount;
import com.thiru.wealthlens.taxengine.input.SalaryComponent;
import com.thiru.wealthlens.taxengine.rules.id.ComponentCode;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A draft's entries as one employer sees them on a day (W-454b1, D-1223): the employer deducts on its estimate of the
 * person's income under "Salaries" (2025 s.392(1); 1961 s.192(1)), so only that employment's pay, at the figures known
 * that day, and the salary-head and Chapter VIII facts it would be told, reach the computation.
 *
 * <p>Another employment keeps its place with no pay, so every entry's position still names the same employment, and the
 * entries naming it are dropped; another employer's salary reaches this view only as Form No. 122 particulars
 * (W-454b2). Other heads are dropped: house property, other sources, gifts, business-trust units, life-policy sums,
 * the house-reinvestment entries, arrears shares and lump sums (whose employer the draft does not record); a provident
 * fund's taxable interest, other-sources income, is taken as nil. Chapter VIII claims stay as entered, taken as declared
 * to the employer until W-454d separates declared from proved.
 */
public final class EmployerView {

    private EmployerView() {
    }

    /**
     * @param entered the draft's entries
     * @param employment the employment's position in {@code entered.employments()}
     * @param changes what the employer reckoned its components at before each change became known
     * @param asOf the day the employer estimates on
     */
    public static EnteredFacts of(EnteredFacts entered, int employment, List<EmployerYear.PayChange> changes, LocalDate asOf) {
        return new EnteredFacts(employments(entered.employments(), employment, changes, asOf), entered.tenancies(),
                entered.leaveTravel(), entered.allowanceUses(), entered.disabledTransport(),
                named(entered.retirementPayments(), r -> r.employment(), employment),
                named(entered.accommodations(), a -> a.employment(), employment),
                named(entered.medicalTreatmentAbroad(), m -> m.employment(), employment),
                named(entered.vehicles(), v -> v.employment(), employment), named(entered.meals(), m -> m.employment(), employment),
                named(entered.gifts(), g -> g.employment(), employment), named(entered.loans(), l -> l.employment(), employment),
                named(entered.expenseBenefits(), e -> e.employment(), employment),
                named(entered.assetsLent(), a -> a.employment(), employment),
                named(entered.assetsTransferred(), a -> a.employment(), employment),
                named(entered.householdBenefits(), h -> h.employment(), employment),
                named(entered.childEducation(), c -> c.employment(), employment),
                named(entered.shareAllotments(), s -> s.employment(), employment),
                named(entered.employerContributions(), c -> c.employment(), employment), entered.retirementFundHistory(),
                named(entered.recognisedFundInterest(), r -> r.employment(), employment), entered.qualifyingPayments(),
                entered.lifeInsurancePolicies(), entered.healthPayments(), entered.disabledDependantSupport(),
                entered.specifiedDiseaseTreatment(), entered.educationLoanInterest(), entered.purposeLoanInterest(),
                entered.agniveerCorpusFund(), entered.rentDeclaration(), entered.donations(), List.of(), List.of(),
                entered.providentFundAccounts().stream().map(EmployerView::withoutTaxableInterest).toList(), List.of(),
                List.of(), List.of(), entered.claimedLifePolicies(), entered.absorptionOrder(), List.of(), List.of(),
                List.of(), List.of());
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
            LocalDate asOf) {
        Map<ComponentCode, Money> reckonedBefore = changes.stream().filter(change -> change.knownOn().isAfter(asOf))
                .sorted(Comparator.comparing(EmployerYear.PayChange::knownOn))
                .collect(Collectors.toMap(EmployerYear.PayChange::code, EmployerYear.PayChange::annualAmountBefore,
                        (earliest, later) -> earliest));
        return IntStream.range(0, all.size()).mapToObj(i -> {
            Employment employment = all.get(i);
            List<SalaryComponent> pay = i != chosen ? List.of() : employment.components().stream()
                    .map(c -> new SalaryComponent(c.code(), reckonedBefore.getOrDefault(c.code(), c.annualAmount()))).toList();
            return new Employment(pay, employment.termsIncludeDearnessAllowance(), employment.employerKind(),
                    employment.dearnessAllowanceCountsForRetirement(), employment.companyEmployer());
        }).toList();
    }

    private static <T> List<T> named(List<T> entries, ToIntFunction<T> employmentOf, int employment) {
        return entries.stream().filter(entry -> employmentOf.applyAsInt(entry) == employment).toList();
    }

    private static ProvidentFundAccount withoutTaxableInterest(ProvidentFundAccount account) {
        return new ProvidentFundAccount(account.contributed(), account.employerContributes(), Money.ZERO);
    }
}
