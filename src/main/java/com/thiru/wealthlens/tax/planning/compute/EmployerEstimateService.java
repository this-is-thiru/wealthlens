package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaim;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.AverageRate;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EmployerView;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One employer's estimate of the year, computed on every request and stored nowhere (W-454b1, W-454b2; D-1223 – D-1225).
 * Up to three computations: the employer's own salary, it with every told particular, and the floor's set where it differs.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EmployerEstimateService {

    /** The rule whose notice is the engine asking for the landlord's particulars (ExemptionNode; D-167). */
    private static final String LANDLORD_PARTICULARS_RULE = "SAL-HOUSE-RENT-LANDLORD-PAN";

    /** The node that values each perquisite, one income line apiece (PerquisiteNode); its ids are not in an exposed package. */
    private static final String PERQUISITES_NODE = "salary.perquisites";

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final ParticularsOnFile particularsOnFile;
    private final Clock clock;

    /**
     * @param employmentId the employment's id in the draft (W-504b)
     * @param asOf the day of the estimate; today where absent
     * @throws IllegalArgumentException if the draft is not this account's, names no such employment, or the day falls
     *     outside its tax year
     */
    public EmployerEstimate estimate(String email, String draftId, String employmentId, Optional<LocalDate> asOf) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        return estimate(email, owned, employment(owned, employmentId), asOf.orElseGet(() -> LocalDate.now(clock)));
    }

    /** The position of the employment with this id, refused where the draft holds none (W-504b). */
    static int employment(DraftService.OwnedDraft owned, String employmentId) {
        int employment = owned.entryIds().employmentIndex(employmentId);
        if (employment < 0) {
            throw new BadRequestException("The draft has no employment " + employmentId);
        }
        return employment;
    }

    /**
     * The estimate on a draft already read, so a projection reads it once for every run (W-454c).
     *
     * @throws IllegalArgumentException if the draft names no such employment, or the day falls outside its tax year
     */
    public EmployerEstimate estimate(String email, DraftService.OwnedDraft owned, int employment, LocalDate day) {
        return estimate(email, owned, employment, day, true);
    }

    /**
     * The estimate as if every claim declared were proved by the employer's cut-off: the other side of the projection's
     * headline (W-454d).
     */
    EmployerEstimate estimateAsDeclared(String email, DraftService.OwnedDraft owned, int employment, LocalDate day) {
        return estimate(email, owned, employment, day, false);
    }

    /**
     * What the declared claims the year's table reaches come to beyond what is evidenced (Rules 2026 r.205(2); W-454d):
     * the amount an employer stops counting after its cut-off.
     */
    Money unprovedClaims(String email, DraftService.OwnedDraft owned, int employment, LocalDate day) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        EnteredFacts entered = entered(owned);
        Optional<EmployerYear> employerYear = employerYear(owned, employment);
        Set<EvidencedClaim> claims = taxLaw.claimsEvidencedForSalaryDeduction(year);
        ThirdPartyParticulars particulars = particulars(owned);
        Money amount = evidenced(owned, year).notEvidencedOf(evidencedKinds(claims));
        if (claims.contains(EvidencedClaim.HOUSE_RENT_ALLOWANCE)
                && asksLandlordParticulars(email, owned, employment, day, entered, employerYear, particulars)) {
            amount = amount.plus(particulars.rentNotSupported(entered));
        }
        boolean houseToldOnDay = employerYear.flatMap(told -> told.particularsOn(day))
                .filter(told -> told.kinds().contains(FurnishedParticular.HOUSE_PROPERTY_LOSS)).isPresent();
        return claims.contains(EvidencedClaim.HOUSE_PROPERTY_INTEREST) && houseToldOnDay
                ? amount.plus(particulars.interestNotSupported(entered)) : amount;
    }

    /**
     * The computation behind the employment's last run of the year — its leaving day, else the year's last — with the
     * particulars told by then and the claims as counted after any cut-off: the employer's side of the forecast's drivers
     * (W-113a C2a). Where nothing was told, the employer's own salary alone.
     */
    ComputedTax yearEndView(String email, DraftService.OwnedDraft owned, int employment) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        Optional<EmployerYear> employerYear = employerYear(owned, employment);
        LocalDate day = employerYear.flatMap(EmployerYear::leftOn).orElse(year.endsOn());
        EnteredFacts entered = employerYear.flatMap(EmployerYear::proofsDueBy).filter(day::isAfter).isPresent()
                ? supportedAfterCutOff(email, owned, employment, day, employerYear) : entered(owned);
        List<EmployerYear.PayChange> changes = employerYear.map(EmployerYear::changes).orElse(List.of());
        Set<FurnishedParticular> told = employerYear.flatMap(employerYearOf -> employerYearOf.particularsOn(day))
                .map(EmployerYear.Particulars::kinds).orElse(Set.of());
        return new Bills(email, owned, regimeOf(employerYear, year), day, entered, employment, changes).computed(told);
    }

    /**
     * After the employer's cut-off the claims the year's table reaches count only as far as they are evidenced (2025
     * s.392(5)(b), Rules 2026 r.205(2); W-454d); before it, and where no cut-off is entered, as declared.
     */
    private EmployerEstimate estimate(String email, DraftService.OwnedDraft owned, int employment, LocalDate day,
            boolean cutAfterProofsDue) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        if (!year.contains(day)) {
            throw new IllegalArgumentException("asOf must fall in the draft's tax year, " + year.startsOn() + " to "
                    + year.endsOn());
        }
        EnteredFacts entered = entered(owned);
        if (employment < 0 || employment >= entered.employments().size()) {
            throw new IllegalArgumentException("employment names position " + employment + " but /entered/employments holds "
                    + entered.employments().size());
        }
        Optional<EmployerYear> employerYear = employerYear(owned, employment);
        if (cutAfterProofsDue && employerYear.flatMap(EmployerYear::proofsDueBy).filter(day::isAfter).isPresent()) {
            entered = supportedAfterCutOff(email, owned, employment, day, employerYear);
        }
        List<EmployerYear.PayChange> changes = employerYear.map(EmployerYear::changes).orElse(List.of());
        RegimeCode regime = regimeOf(employerYear, year);
        Bills bills = new Bills(email, owned, regime, day, entered, employment, changes);
        ComputedTax own = bills.computed(Set.of());
        Money ownSalary = own.figures().bill();
        Optional<EmployerYear.Particulars> told = employerYear.flatMap(employerYearOf -> employerYearOf.particularsOn(day));
        Money beforeFloor = told.map(particulars -> bills.of(particulars.kinds()).minus(particulars.credits(particulars.kinds())))
                .orElse(ownSalary);
        Money floor = told.map(particulars -> lowest(particulars, bills, taxLaw.particularsLoweringSalaryDeduction(year),
                beforeFloor, ownSalary)).orElse(ownSalary);
        Money salaryAsKnown = EmployerView.salaryOf(EmployerView.of(entered, employment, changes, day, Set.of()), employment);
        Optional<ComputedTax> withoutShares = withoutDeferredShares(employerYear, entered, employment)
                .map(facts -> new Bills(email, owned, regime, day, facts, employment, changes).computed(Set.of()));
        return new EmployerEstimate(owned.entryIds().employmentId(employment), day, regime.value(), salaryAsKnown, ownSalary,
                EmployerView.knownBy(changes, day),
                told, beforeFloor, floor, beforeFloor.isLessThan(floor) ? floor : beforeFloor,
                perquisiteTaxBorne(own, withoutShares.orElse(own),
                        employerYear.map(EmployerYear::perquisiteValueCovered).orElse(Money.ZERO)),
                withoutShares.map(without -> ownSalary.minus(without.figures().bill()).floorAtZero()).orElse(Money.ZERO));
    }

    /**
     * The entries without the shares this employer allots, where it is an eligible start-up and allots any (2025 s.392(3);
     * 1961 s.192(1C); W-459 C2a): the return's "tax on income without including" them (ITR Part B-TTI 8a). Empty otherwise,
     * so the second computation runs only where a deferral applies.
     */
    private static Optional<EnteredFacts> withoutDeferredShares(Optional<EmployerYear> employerYear, EnteredFacts entered,
            int employment) {
        if (employerYear.filter(EmployerYear::eligibleStartUp).isEmpty()
                || entered.shareAllotments().stream().noneMatch(allotment -> allotment.employment() == employment)) {
            return Optional.empty();
        }
        return Optional.of(entered.withShareAllotments(entered.shareAllotments().stream()
                .filter(allotment -> allotment.employment() != employment).toList()));
    }

    /**
     * The tax the employer pays itself instead of deducting it (2025 s.392(2)(b); 1961 s.192(1B); W-458 C2a): its own
     * computation's tax over its total income, on the value covered, that value cut to the perquisites the computation
     * values. Nil where nothing is covered, so a computation is read only where a value is. Where the employer defers the
     * tax on its shares (W-459), the cap is read from the computation without them, so the same value is not both borne and
     * deferred.
     */
    private static Money perquisiteTaxBorne(ComputedTax own, ComputedTax capped, Money covered) {
        if (!covered.isGreaterThan(Money.ZERO)) {
            return Money.ZERO;
        }
        Money perquisites = capped.workings().trace().stream().filter(step -> PERQUISITES_NODE.equals(step.node()))
                .flatMap(step -> step.out().stream()).reduce(Money.ZERO, Money::plus);
        Money counted = covered.isGreaterThan(perquisites) ? perquisites : covered;
        return AverageRate.of(own.figures().bill(), own.figures().totalIncome()).applyTo(counted);
    }

    /**
     * The floor (2025 s.392(4)(b); 1961 s.192(2B) proviso): the tax with only the told particulars the year lets lower the
     * deduction, less only their credits. Where every told particular may lower it, it is the figure before the floor.
     */
    private static Money lowest(EmployerYear.Particulars told, Bills bills, Set<FurnishedParticular> lowering, Money beforeFloor,
            Money ownSalary) {
        Set<FurnishedParticular> kinds = told.kinds().stream().filter(lowering::contains).collect(Collectors.toSet());
        if (kinds.equals(told.kinds())) {
            return beforeFloor;
        }
        return (kinds.isEmpty() ? ownSalary : bills.of(kinds)).minus(told.credits(kinds));
    }

    /**
     * The entries as the employer counts them after its cut-off: the documented claims cut to what is held, a tenancy's
     * rent to nil where the engine asks for its landlords' particulars and they are not on file, and a loan's interest to
     * nil where its lenders' are not (r.205(2) Table Sl. 1, Sl. 3; W-456).
     */
    private EnteredFacts supportedAfterCutOff(String email, DraftService.OwnedDraft owned, int employment, LocalDate day,
            Optional<EmployerYear> employerYear) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        Set<EvidencedClaim> claims = taxLaw.claimsEvidencedForSalaryDeduction(year);
        ThirdPartyParticulars particulars = particulars(owned);
        EnteredFacts facts = evidenced(owned, year).supportedOnly(evidencedKinds(claims));
        if (claims.contains(EvidencedClaim.HOUSE_RENT_ALLOWANCE)
                && asksLandlordParticulars(email, owned, employment, day, entered(owned), employerYear, particulars)) {
            facts = particulars.withRentSupported(facts);
        }
        return claims.contains(EvidencedClaim.HOUSE_PROPERTY_INTEREST) ? particulars.withInterestSupported(facts) : facts;
    }

    /**
     * Whether the employer's view as declared carries the engine's notice asking for the landlord's particulars — where
     * the regime allows the allowance and the year's rent passes the threshold; asked only where a tenancy lacks them.
     */
    private boolean asksLandlordParticulars(String email, DraftService.OwnedDraft owned, int employment, LocalDate day,
            EnteredFacts declared, Optional<EmployerYear> employerYear, ThirdPartyParticulars particulars) {
        if (!particulars.hasRentUnsupported(declared)) {
            return false;
        }
        List<EmployerYear.PayChange> changes = employerYear.map(EmployerYear::changes).orElse(List.of());
        RegimeCode regime = regimeOf(employerYear, TaxYearId.of(owned.draft().getTaxYearStart()));
        EnteredFacts view = EmployerView.of(declared, employment, changes, day, Set.of());
        return taxCalculator.compute(assembler.forEmployer(email, owned, regime, day, view, Set.of())).workings().notices()
                .stream().anyMatch(notice -> notice.relatedRules().contains(LANDLORD_PARTICULARS_RULE));
    }

    private ThirdPartyParticulars particulars(DraftService.OwnedDraft owned) {
        DraftInputs.ThirdParties links = owned.inputs().thirdParties();
        return new ThirdPartyParticulars(links, owned.entryIds(), particularsOnFile.landlordsWithParticulars(links.landlordIds()),
                particularsOnFile.lendersWithParticulars(links.lenderIds()));
    }

    private RegimeCode regimeOf(Optional<EmployerYear> employerYear, TaxYearId year) {
        return employerYear.flatMap(EmployerYear::employerRegime).orElseGet(() -> taxLaw.defaultRegime(year));
    }

    private static Optional<EmployerYear> employerYear(DraftService.OwnedDraft owned, int employment) {
        String employmentId = owned.entryIds().employmentId(employment);
        return owned.inputs().employerYears().stream().filter(candidate -> candidate.employmentId().equals(employmentId))
                .findFirst();
    }

    private static EnteredFacts entered(DraftService.OwnedDraft owned) {
        return owned.inputs().entered() == null ? EnteredFacts.none() : owned.inputs().entered();
    }

    private static EvidencedFacts evidenced(DraftService.OwnedDraft owned, TaxYearId year) {
        return new EvidencedFacts(entered(owned), owned.inputs().evidence(), year);
    }

    private static Set<EvidenceKind> evidencedKinds(Set<EvidencedClaim> claims) {
        Set<EvidenceKind> kinds = EnumSet.noneOf(EvidenceKind.class);
        claims.forEach(claim -> kinds.addAll(EvidenceKind.evidencing(claim)));
        return kinds;
    }

    /** One employer's view computed with a set of told particulars, each set once. */
    @RequiredArgsConstructor
    private final class Bills {

        private final String email;
        private final DraftService.OwnedDraft owned;
        private final RegimeCode regime;
        private final LocalDate day;
        private final EnteredFacts entered;
        private final int employment;
        private final List<EmployerYear.PayChange> changes;

        Money of(Set<FurnishedParticular> told) {
            return computed(told).figures().bill();
        }

        ComputedTax computed(Set<FurnishedParticular> told) {
            EnteredFacts view = EmployerView.of(entered, employment, changes, day, told);
            return taxCalculator.compute(assembler.forEmployer(email, owned, regime, day, view, told));
        }
    }
}
