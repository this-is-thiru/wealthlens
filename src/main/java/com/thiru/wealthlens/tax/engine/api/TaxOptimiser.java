package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.optimise.ClaimPricing;
import com.thiru.wealthlens.tax.engine.optimise.DeductionRoomPricing;
import com.thiru.wealthlens.tax.engine.optimise.FactWeighing;
import com.thiru.wealthlens.tax.engine.optimise.OmittedIncomePricing;
import com.thiru.wealthlens.tax.engine.optimise.RentRoomPricing;
import com.thiru.wealthlens.tax.engine.optimise.RoomFilling;
import com.thiru.wealthlens.tax.engine.optimise.SalaryOptimiser;
import com.thiru.wealthlens.tax.engine.optimise.YearPlanning;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * What a change to the inputs would save: the allocation of the movable pay that leaves the least tax, and each claim, room
 * or rent priced by a second run of the shipped pipeline under the year's pack (W-389d).
 */
@Component
@RequiredArgsConstructor
public class TaxOptimiser {

    private final TaxLaw law;

    /**
     * The allocation of the movable pay that leaves the least tax, the regime chosen on each (W-238a).
     *
     * @throws IllegalArgumentException if the space does not fit the year's pack or the inputs
     */
    public Optimisation optimise(AllocationSpace space) {
        RulePack pack = law.pack(space.base().taxYear());
        return SalaryOptimiser.optimise(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, space.base().regime()), space);
    }

    /**
     * The room left under Schedule XV's ceiling and the tax filling it in the year would save; empty where none is left
     * (W-114a, D-666).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public List<DeductionRoom> priceDeductionRoom(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        return DeductionRoomPricing.price(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs);
    }

    /** Remaining deductions open under the inputs' own regime, by payment across rule rows. */
    public Map<DeductionPayment, DeductionRoom> roomToPay(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        return DeductionRoomPricing.roomToPay(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs);
    }

    /** The same year with the given payment added, for comparison across regimes and people. */
    public EngineInputs paying(EngineInputs inputs, DeductionPayment payment, Money amount) {
        RulePack pack = law.pack(inputs.taxYear());
        return DeductionRoomPricing.paying(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs, payment, amount);
    }

    /**
     * The bill with every room of {@code families} filled in one run (W-122b C3a, D-720): the lower end of a coarse
     * figure's band, the rooms counted together so an overlap is counted once. With nothing to fill, the bill as the
     * inputs stand.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Money billWithRoomsFilled(EngineInputs inputs, Set<RoomFamily> families) {
        RulePack pack = law.pack(inputs.taxYear());
        return RoomFilling.billWithRoomsFilled(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs, families);
    }

    /**
     * Each claim the inputs' computation allows, with what it takes off total income and off the bill, each measured by
     * a second run with the claim withheld (W-118 C1a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public List<PricedClaim> priceClaims(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        return ClaimPricing.price(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs).stream()
                .map(measured -> new PricedClaim(ClaimPlaybook.of(measured.claim(), pack), measured.allowed(), measured.worth(),
                        measured.finalAmount(), measured.finalAmountWithout()))
                .toList();
    }

    /**
     * What rent the draft does not yet reflect would take off the bill; empty where it would earn nothing more (W-115,
     * D-670).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Optional<RentRoom> priceRentRoom(EngineInputs inputs) {
        RulePack pack = law.pack(inputs.taxYear());
        return RentRoomPricing.price(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs);
    }

    /**
     * How much tax adding an omitted other-source income item would add to the bill, measured by a second run (W-324 C2a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Money priceOmittedIncome(EngineInputs inputs, OtherSourceKind kind, Money omitted) {
        RulePack pack = law.pack(inputs.taxYear());
        return OmittedIncomePricing.price(TaxCalculator.REGISTRY, pack, TaxLaw.regime(pack, inputs.regime()), inputs, kind,
                omitted);
    }

    /**
     * Every step the person can still take on the year, each priced alone, and the steps that work best together (W-940, W-941). The
     * inputs' regime is the one the person stands in.
     *
     * @param turnedDown the steps the person will not take: priced, but in neither set (W-944)
     * @throws IllegalArgumentException where no pack ships for the year, it has no such regime, or the inputs are refused
     */
    public YearPlan planYear(EngineInputs inputs, Set<PlannedStep> turnedDown) {
        RulePack pack = law.pack(inputs.taxYear());
        TaxLaw.regime(pack, inputs.regime());
        return YearPlanning.of(TaxCalculator.REGISTRY, pack, inputs, turnedDown).plan();
    }

    /**
     * The steps of {@link #planYear} that work best together, without pricing each alone (W-945).
     *
     * @throws IllegalArgumentException as {@link #planYear}
     */
    public YearPlan.Best bestTogether(EngineInputs inputs, Set<PlannedStep> turnedDown) {
        RulePack pack = law.pack(inputs.taxYear());
        TaxLaw.regime(pack, inputs.regime());
        return YearPlanning.of(TaxCalculator.REGISTRY, pack, inputs, turnedDown).best();
    }

    /**
     * The unsettled facts that could change {@link #planYear}'s answer, the most tax at stake first (W-942).
     *
     * @param turnedDown the steps the person will not take
     * @param unsettled the families of entries the person has not finished
     * @param reported income others reported and the entries lack
     * @throws IllegalArgumentException as {@link #planYear}
     */
    public List<WeighedFact> weighFacts(EngineInputs inputs, Set<PlannedStep> turnedDown, Set<RoomFamily> unsettled,
            List<OmittedIncome> reported) {
        RulePack pack = law.pack(inputs.taxYear());
        TaxLaw.regime(pack, inputs.regime());
        return FactWeighing.weigh(TaxCalculator.REGISTRY, pack, inputs, turnedDown, unsettled, reported);
    }
}
