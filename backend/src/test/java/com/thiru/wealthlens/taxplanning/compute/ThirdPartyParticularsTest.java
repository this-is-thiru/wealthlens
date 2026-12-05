package com.thiru.wealthlens.taxplanning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.input.HouseOccupancy;
import com.thiru.wealthlens.taxengine.input.HouseProperty;
import com.thiru.wealthlens.taxengine.input.HousingLoan;
import com.thiru.wealthlens.taxengine.input.LoanUse;
import com.thiru.wealthlens.taxengine.input.Tenancy;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.money.Rate;
import com.thiru.wealthlens.taxengine.rules.temporal.DateRange;
import com.thiru.wealthlens.taxplanning.workspace.DraftInputs;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Each tenancy and loan counted after the employer's cut-off only where its own parties' particulars are on file (W-456). */
class ThirdPartyParticularsTest {

    private static final DateRange YEAR = DateRange.between(LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31"));

    @Test
    void withRentSupported_whenOneOfTwoLandlordsLacksParticulars_holdsThatTenancysRentToNil() {
        // Given — tenancy 0 let by L1 and L2, only L1 on file; tenancy 1 by L1; tenancy 2 the assessee's own, linked to none
        EnteredFacts facts = renting(new Tenancy(YEAR, "BENGALURU", false, Money.of("240000")),
                new Tenancy(YEAR, "BENGALURU", false, Money.of("120000")), new Tenancy(YEAR, "BENGALURU", true, Money.ZERO));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of("L1", "L2"),
                List.of(), List.of(new DraftInputs.ThirdParties.TenancyLandlord(0, "L1"),
                        new DraftInputs.ThirdParties.TenancyLandlord(0, "L2"), new DraftInputs.ThirdParties.TenancyLandlord(1, "L1")),
                List.of()), Set.of("L1"), Set.of());

        // When
        EnteredFacts cut = particulars.withRentSupported(facts);

        // Then — 2,40,000 not supported; 1,20,000 kept; the own home is never cut
        assertThat(cut.tenancies().get(0).rentPaid()).isEqualTo(Money.ZERO);
        assertThat(cut.tenancies().get(1).rentPaid()).isEqualTo(Money.of("120000"));
        assertThat(particulars.rentNotSupported(facts)).isEqualTo(Money.of("240000"));
        assertThat(particulars.hasRentUnsupported(facts)).isTrue();
    }

    @Test
    void hasRentUnsupported_whenEveryTenancysLandlordsAreOnFile_isFalse() {
        // Given
        EnteredFacts facts = renting(new Tenancy(YEAR, "BENGALURU", false, Money.of("360000")));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of("L1"), List.of(),
                List.of(new DraftInputs.ThirdParties.TenancyLandlord(0, "L1")), List.of()), Set.of("L1"), Set.of());

        // When / Then
        assertThat(particulars.hasRentUnsupported(facts)).isFalse();
        assertThat(particulars.rentNotSupported(facts)).isEqualTo(Money.ZERO);
    }

    @Test
    void withInterestSupported_whenALoanNamesNoLender_takesItsInterestButNotTheChapterEightPart() {
        // Given — house 0's loan 0 lent by B1 (on file); loan 1 linked to nobody: 1,50,000 payable, of which 10,000 is
        // taken under Chapter VIII instead, and 20,000 before completion. Under the head: 1,40,000 + 20,000 = 1,60,000
        HousingLoan linked = loan("90000", "0", "0");
        HousingLoan unlinked = loan("150000", "20000", "10000");
        EnteredFacts facts = EnteredFacts.none().withHouseProperties(List.of(new HouseProperty(HouseOccupancy.LET,
                Money.of("120000"), Money.of("120000"), Money.ZERO, false, Money.ZERO, Rate.percent("100"), Money.ZERO,
                Optional.of(LocalDate.parse("2020-04-01")), List.of(linked, unlinked))));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of(), List.of("B1"),
                List.of(), List.of(new DraftInputs.ThirdParties.LoanLender(0, 0, "B1"))), Set.of(), Set.of("B1"));

        // When
        HouseProperty cut = particulars.withInterestSupported(facts).houseProperties().getFirst();

        // Then
        assertThat(cut.loans().getFirst()).isEqualTo(linked);
        assertThat(cut.loans().get(1).interestPayable()).isEqualTo(Money.of("10000"));
        assertThat(cut.loans().get(1).preConstructionInterest()).isEqualTo(Money.ZERO);
        assertThat(cut.loans().get(1).interestDeductedUnderChapterEight()).isEqualTo(Money.of("10000"));
        assertThat(particulars.interestNotSupported(facts)).isEqualTo(Money.of("160000"));
    }

    private static EnteredFacts renting(Tenancy... tenancies) {
        return EnteredFacts.none().withTenancies(List.of(tenancies));
    }

    private static HousingLoan loan(String interest, String preConstruction, String chapterEight) {
        return new HousingLoan(LoanUse.ACQUISITION_OR_CONSTRUCTION, LocalDate.parse("2020-01-15"), Money.of(interest),
                Money.of(preConstruction), Money.of(chapterEight), true, false);
    }
}
