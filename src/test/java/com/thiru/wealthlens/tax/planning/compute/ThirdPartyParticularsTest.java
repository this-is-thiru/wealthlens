package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.HouseOccupancy;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.input.LoanUse;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryIds.EntryIds;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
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
                List.of(), List.of(new DraftInputs.ThirdParties.TenancyLandlord("t0", "L1"),
                        new DraftInputs.ThirdParties.TenancyLandlord("t0", "L2"),
                        new DraftInputs.ThirdParties.TenancyLandlord("t1", "L1")),
                List.of()), EntryIds.of(3), Set.of("L1"), Set.of());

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
                List.of(new DraftInputs.ThirdParties.TenancyLandlord("t0", "L1")), List.of()), EntryIds.of(1), Set.of("L1"), Set.of());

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
                List.of(), List.of(new DraftInputs.ThirdParties.LoanLender("h0", "l0-0", "B1"))), EntryIds.of(0, 2),
                Set.of(), Set.of("B1"));

        // When
        HouseProperty cut = particulars.withInterestSupported(facts).houseProperties().getFirst();

        // Then
        assertThat(cut.loans().getFirst()).isEqualTo(linked);
        assertThat(cut.loans().get(1).interestPayable()).isEqualTo(Money.of("10000"));
        assertThat(cut.loans().get(1).preConstructionInterest()).isEqualTo(Money.ZERO);
        assertThat(cut.loans().get(1).interestDeductedUnderChapterEight()).isEqualTo(Money.of("10000"));
        assertThat(particulars.interestNotSupported(facts)).isEqualTo(Money.of("160000"));
    }

    @Test
    void landlordsLacking_whenOneTenancyLacksParticularsAndAnotherIsUnlinked_namesEachByItsPeriod() {
        // Given — tenancy 0 let by L1 (on file); tenancy 1 by L2 (no PAN), open-ended; tenancy 2 the assessee's own;
        // tenancy 3 linked to nobody
        EnteredFacts facts = renting(
                new Tenancy(DateRange.between(LocalDate.parse("2026-04-01"), LocalDate.parse("2026-09-30")), "BENGALURU",
                        false, Money.of("300000")),
                new Tenancy(DateRange.fromOnwards(LocalDate.parse("2026-10-01")), "BENGALURU", false, Money.of("360000")),
                new Tenancy(YEAR, "BENGALURU", true, Money.ZERO),
                new Tenancy(DateRange.between(LocalDate.parse("2026-06-01"), LocalDate.parse("2026-08-31")), "BENGALURU",
                        false, Money.of("30000")));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of("L1", "L2"),
                List.of(), List.of(new DraftInputs.ThirdParties.TenancyLandlord("t0", "L1"),
                        new DraftInputs.ThirdParties.TenancyLandlord("t1", "L2")), List.of()), EntryIds.of(4), Set.of("L1"), Set.of());

        // When
        List<String> says = particulars.landlordsLacking(facts, LocalDate.parse("2027-03-31"), code -> code + ": {from} – {to}");

        // Then — tenancy 1 runs to the year's end; the own home is never named
        assertThat(says).containsExactly("LANDLORD_NOT_ON_FILE_FOR: 1 October 2026 – 31 March 2027",
                "LANDLORD_NOT_LINKED: 1 June 2026 – 31 August 2026");
    }

    @Test
    void landlordsLacking_whenEveryTenancysLandlordsAreOnFile_isEmpty() {
        // Given
        EnteredFacts facts = renting(new Tenancy(YEAR, "BENGALURU", false, Money.of("360000")));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of("L1"), List.of(),
                List.of(new DraftInputs.ThirdParties.TenancyLandlord("t0", "L1")), List.of()), EntryIds.of(1), Set.of("L1"), Set.of());

        // When / Then
        assertThat(particulars.landlordsLacking(facts, LocalDate.parse("2027-03-31"), code -> code)).isEmpty();
    }

    @Test
    void lendersLacking_whenOneLoansLenderLacksParticularsAndAnotherIsUnlinked_namesEachByItsDay() {
        // Given — loan 0 lent by B1 (on file); loan 1 by B2 (no PAN), taken 15 June 2020; loan 2 linked to nobody
        HousingLoan taken = new HousingLoan(LoanUse.ACQUISITION_OR_CONSTRUCTION, LocalDate.parse("2020-06-15"),
                Money.of("50000"), Money.ZERO, Money.ZERO, true, false);
        EnteredFacts facts = EnteredFacts.none().withHouseProperties(List.of(new HouseProperty(HouseOccupancy.LET,
                Money.of("120000"), Money.of("120000"), Money.ZERO, false, Money.ZERO, Rate.percent("100"), Money.ZERO,
                Optional.of(LocalDate.parse("2020-04-01")), List.of(loan("90000", "0", "0"), taken, loan("10000", "0", "0")))));
        ThirdPartyParticulars particulars = new ThirdPartyParticulars(new DraftInputs.ThirdParties(List.of(),
                List.of("B1", "B2"), List.of(), List.of(new DraftInputs.ThirdParties.LoanLender("h0", "l0-0", "B1"),
                        new DraftInputs.ThirdParties.LoanLender("h0", "l0-1", "B2"))), EntryIds.of(0, 3), Set.of(), Set.of("B1"));

        // When
        List<String> says = particulars.lendersLacking(facts, code -> code + ": {on}");

        // Then — the helper's loans are taken 15 January 2020
        assertThat(says).containsExactly("LENDER_NOT_ON_FILE_FOR: 15 June 2020", "LENDER_NOT_LINKED: 15 January 2020");
    }

    private static EnteredFacts renting(Tenancy... tenancies) {
        return EnteredFacts.none().withTenancies(List.of(tenancies));
    }

    private static HousingLoan loan(String interest, String preConstruction, String chapterEight) {
        return new HousingLoan(LoanUse.ACQUISITION_OR_CONSTRUCTION, LocalDate.parse("2020-01-15"), Money.of(interest),
                Money.of(preConstruction), Money.of(chapterEight), true, false);
    }
}
