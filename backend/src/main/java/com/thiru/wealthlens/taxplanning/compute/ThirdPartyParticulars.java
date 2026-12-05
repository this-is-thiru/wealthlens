package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.input.HouseProperty;
import com.thiru.wealthlens.taxengine.input.HousingLoan;
import com.thiru.wealthlens.taxengine.input.Tenancy;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.workspace.DraftInputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Whether each tenancy's landlords and each loan's lenders have the particulars an employer needs on file (Rules 2026
 * r.205(2) Table Sl. 1 and Sl. 3; 1961 r.26C(2); W-456): after its cut-off an employer counts a tenancy's rent, or a
 * loan's interest, only where they are. A tenancy or loan linked to nobody has none on file. Rent is cut only when the
 * engine asks for the landlord's particulars, which is the engine's to decide from the year's threshold (W-119d).
 *
 * @param links which named party belongs to which tenancy or loan
 * @param landlordsOnFile the ids of landlords with name, address and PAN on file
 * @param lendersOnFile the ids of lenders with name, address and PAN on file
 */
record ThirdPartyParticulars(DraftInputs.ThirdParties links, Set<String> landlordsOnFile, Set<String> lendersOnFile) {

    ThirdPartyParticulars {
        landlordsOnFile = Set.copyOf(landlordsOnFile);
        lendersOnFile = Set.copyOf(lendersOnFile);
    }

    /** Whether some tenancy, not the assessee's own, lacks its landlords' particulars. */
    boolean hasRentUnsupported(EnteredFacts facts) {
        for (int i = 0; i < facts.tenancies().size(); i++) {
            if (!facts.tenancies().get(i).ownedByAssessee() && !isTenancySupported(i)) {
                return true;
            }
        }
        return false;
    }

    /** The facts with the rent of each tenancy lacking its landlords' particulars held to nil. */
    EnteredFacts withRentSupported(EnteredFacts facts) {
        List<Tenancy> cut = new ArrayList<>();
        for (int i = 0; i < facts.tenancies().size(); i++) {
            Tenancy tenancy = facts.tenancies().get(i);
            cut.add(tenancy.ownedByAssessee() || isTenancySupported(i) ? tenancy : tenancy.withRentPaid(Money.ZERO));
        }
        return facts.withTenancies(cut);
    }

    /**
     * The facts with each loan lacking its lenders' particulars bearing no interest under the head: its interest payable
     * cut to the part a Chapter VIII deduction takes instead, which is left to that claim's own evidence (W-454d), and
     * nothing before completion.
     */
    EnteredFacts withInterestSupported(EnteredFacts facts) {
        List<HouseProperty> houses = new ArrayList<>();
        for (int house = 0; house < facts.houseProperties().size(); house++) {
            HouseProperty property = facts.houseProperties().get(house);
            List<HousingLoan> loans = new ArrayList<>();
            for (int loan = 0; loan < property.loans().size(); loan++) {
                HousingLoan held = property.loans().get(loan);
                loans.add(isLoanSupported(house, loan) ? held : new HousingLoan(held.use(), held.borrowedOn(),
                        held.interestDeductedUnderChapterEight(), Money.ZERO, held.interestDeductedUnderChapterEight(), held.lenderCertificateHeld(),
                        held.payableOutsideIndiaUntaxed()));
            }
            houses.add(new HouseProperty(property.occupancy(), property.expectedLettingValue(), property.rentReceivable(),
                    property.unrealisedRent(), property.vacantPartOfYear(), property.localTaxesPaid(),
                    property.ownershipShare(), property.arrearsReceived(), property.acquiredOrConstructedOn(), loans));
        }
        return facts.withHouseProperties(houses);
    }

    /** The rent of the tenancies lacking their landlords' particulars. */
    Money rentNotSupported(EnteredFacts facts) {
        Money rent = Money.ZERO;
        for (int i = 0; i < facts.tenancies().size(); i++) {
            Tenancy tenancy = facts.tenancies().get(i);
            rent = tenancy.ownedByAssessee() || isTenancySupported(i) ? rent : rent.plus(tenancy.rentPaid());
        }
        return rent;
    }

    /** The interest under the head, before and after completion, of the loans lacking their lenders' particulars. */
    Money interestNotSupported(EnteredFacts facts) {
        Money interest = Money.ZERO;
        for (int house = 0; house < facts.houseProperties().size(); house++) {
            List<HousingLoan> loans = facts.houseProperties().get(house).loans();
            for (int loan = 0; loan < loans.size(); loan++) {
                HousingLoan held = loans.get(loan);
                interest = isLoanSupported(house, loan) ? interest : interest.plus(held.interestPayable())
                        .minus(held.interestDeductedUnderChapterEight()).plus(held.preConstructionInterest());
            }
        }
        return interest;
    }

    private boolean isTenancySupported(int tenancy) {
        List<String> landlords = links.landlordsOf(tenancy);
        return !landlords.isEmpty() && landlordsOnFile.containsAll(landlords);
    }

    private boolean isLoanSupported(int house, int loan) {
        List<String> lenders = links.lendersOf(house, loan);
        return !lenders.isEmpty() && lendersOnFile.containsAll(lenders);
    }
}
