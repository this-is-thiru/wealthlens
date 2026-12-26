package com.thiru.wealthlens.tax.engine.golden;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.ElectionComparison;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.HouseOccupancy;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.input.LoanUse;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The elections compared together (W-394, D-1147) on {@link HouseElectionPipelineTest}'s first fixture: TY 2026-27, the harness
 * taxpayer, ₹15,00,000 of other-sources interest, houses A and B letting value 3,00,000, C letting value 4,00,000 with interest
 * 6,00,000 on its acquisition loan, A and C entered as own residences. Worked by hand:
 * <ul>
 *   <li>New regime, A and B specified: C is valued 4,00,000 − 1,20,000 − 6,00,000 = −3,20,000, and the new regime sets no
 *       house-property loss off ({@code DIS-NEW-TAX-REGIME-NO-SETOFF}, s.202(2)(b)(ii)), so total income is 15,00,000;
 *       {@code RATE-SLAB-NEW-TAX-REGIME}: 20,000 + 40,000 + 45,000 = 1,05,000, cess 4% → 1,09,200. Any other specification
 *       assesses A or B at 3,00,000 − 90,000 = 2,10,000 more, so A and B is the cheapest.
 *   <li>Old regime at its best (A and B): 2,10,600, {@code HouseElectionPipelineTest}'s working.
 * </ul>
 */
class ElectionComparisonPipelineTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2026))));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    private static HouseProperty house(HouseOccupancy occupancy, String lettingValue, List<HousingLoan> loans) {
        return new HouseProperty(occupancy, Money.of(lettingValue), Money.ZERO, Money.ZERO, false, Money.ZERO,
                Rate.percent("100"), Money.ZERO,
                loans.isEmpty() ? Optional.empty() : Optional.of(LocalDate.of(2024, 1, 15)), loans);
    }

    @Test
    void compareElections_whenAThirdHouseIsHeavilyMortgaged_advisesTheNewRegimeAndLeavingItOut() {
        // Given
        HousingLoan loan = new HousingLoan(LoanUse.ACQUISITION_OR_CONSTRUCTION, LocalDate.of(2023, 5, 1),
                Money.of("600000"), Money.ZERO, Money.ZERO, true, false);
        List<HouseProperty> houses = List.of(house(HouseOccupancy.OWN_RESIDENCE, "300000", List.of()),
                house(HouseOccupancy.NOT_LET, "300000", List.of()),
                house(HouseOccupancy.OWN_RESIDENCE, "400000", List.of(loan)));

        // When
        ElectionComparison comparison = CALCULATOR.compareElections(GoldenCaseRunner.housesWithInterest(TaxYearId.of(2026),
                new RegimeCode("FIRST_SCHEDULE_RATES"), houses, Money.of("1500000")));

        // Then
        assertThat(comparison.elections()).extracting(ElectionComparison.Resolved::election)
                .containsExactly("REGIME", "HOUSES", "SET_OFF_ORDER");
        ElectionComparison.Resolved regime = comparison.elections().get(0);
        assertThat(regime.chosen()).contains("NEW_TAX_REGIME");
        assertThat(regime.priced()).extracting(ElectionComparison.Priced::bill)
                .contains(Money.of("109200"), Money.of("210600"));
        ElectionComparison.Resolved specified = comparison.elections().get(1);
        assertThat(specified.chosen()).startsWith("own residences: properties [1, 2]");
        assertThat(specified.priced()).filteredOn(priced -> priced.choice().equals(specified.chosen()))
                .extracting(ElectionComparison.Priced::bill).containsExactly(Money.of("109200"));
        assertThat(specified.priced()).filteredOn(priced -> priced.choice().equals(specified.chosen()))
                .extracting(ElectionComparison.Priced::ownResidences).containsExactly(List.of(0, 1));
        assertThat(specified.mode()).isEqualTo("AUTO_OPTIMISE");
        assertThat(comparison.elections().get(2).priced()).isNotEmpty().allSatisfy(priced -> {
            assertThat(priced.choice()).isEqualTo("absorption order " + priced.absorptionOrder());
            assertThat(priced.absorptionOrder()).isNotEmpty();
            assertThat(priced.ownResidences()).isEmpty();
        });
    }
}
