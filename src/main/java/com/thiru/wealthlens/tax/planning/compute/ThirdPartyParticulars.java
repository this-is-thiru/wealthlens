package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.LandlordGap;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.UnsupportedTenancy;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.LenderGap;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.UnsupportedLoan;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryIds;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Whether each tenancy's landlords and each loan's lenders have the particulars an employer needs on file (Rules 2026
 * r.205(2) Table Sl. 1 and Sl. 3; 1961 r.26C(2); W-456): after its cut-off an employer counts a tenancy's rent, or a
 * loan's interest, only where they are. A tenancy or loan linked to nobody has none on file. Rent is cut only when the
 * engine asks for the landlord's particulars, which is the engine's to decide from the year's threshold (W-119d). The
 * claim-integrity panel and the document checklist say the same test per tenancy and per loan (W-464).
 *
 * <p>A link names its tenancy, house property or loan by the id the draft gave it (W-504a), so a position in the entered
 * facts is looked up in {@code entryIds} first.
 *
 * @param links which named party belongs to which tenancy or loan, by id
 * @param entryIds the id each tenancy, house property and loan of the entered facts carries, in entry order
 * @param landlordsOnFile the ids of landlords with name, address and PAN on file
 * @param lendersOnFile the ids of lenders with name, address and PAN on file
 */
record ThirdPartyParticulars(DraftInputs.ThirdParties links, DraftEntryIds.EntryIds entryIds, Set<String> landlordsOnFile,
        Set<String> lendersOnFile) {

    /** A date as the content's sentences read it, the form the engine's own explanations take (W-327d2, D-688). */
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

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

    /**
     * Each tenancy, not the assessee's own, lacking its landlords' particulars, in entry order; one with no end runs to the
     * year's end (W-847).
     */
    List<UnsupportedTenancy> unsupportedTenancies(EnteredFacts facts, LocalDate yearEndsOn) {
        List<UnsupportedTenancy> unsupported = new ArrayList<>();
        for (int i = 0; i < facts.tenancies().size(); i++) {
            Tenancy tenancy = facts.tenancies().get(i);
            if (!tenancy.ownedByAssessee() && !isTenancySupported(i)) {
                unsupported.add(new UnsupportedTenancy(entryIds.tenancyId(i), tenancy.occupiedFrom(),
                        tenancy.occupiedUntil().orElse(yearEndsOn), links.landlordsOf(entryIds.tenancyId(i)).isEmpty()
                                ? LandlordGap.NOT_LINKED : LandlordGap.PARTICULARS_NOT_ON_FILE, tenancy.location()));
            }
        }
        return unsupported;
    }

    /**
     * A sentence for each of {@link #unsupportedTenancies}, the tenancy named by its period; none when every one has them.
     *
     * @param sentence the year's evidence sentence for a code
     */
    List<String> landlordsLacking(EnteredFacts facts, LocalDate yearEndsOn, UnaryOperator<String> sentence) {
        return unsupportedTenancies(facts, yearEndsOn).stream().map(tenancy -> sentence.apply(switch (tenancy.gap()) {
            case NOT_LINKED -> "LANDLORD_NOT_LINKED";
            case PARTICULARS_NOT_ON_FILE -> "LANDLORD_NOT_ON_FILE_FOR";
        }).replace("{from}", DAY_MONTH_YEAR.format(tenancy.from())).replace("{to}", DAY_MONTH_YEAR.format(tenancy.to()))).toList();
    }

    /** Each loan lacking its lenders' particulars, in entry order (W-876). */
    List<UnsupportedLoan> unsupportedLoans(EnteredFacts facts) {
        List<UnsupportedLoan> unsupported = new ArrayList<>();
        for (int house = 0; house < facts.houseProperties().size(); house++) {
            List<HousingLoan> loans = facts.houseProperties().get(house).loans();
            for (int loan = 0; loan < loans.size(); loan++) {
                if (!isLoanSupported(house, loan)) {
                    String houseId = entryIds.houseId(house);
                    String loanId = entryIds.loanId(house, loan);
                    unsupported.add(new UnsupportedLoan(houseId, loanId, loans.get(loan).borrowedOn(),
                            links.lendersOf(houseId, loanId).isEmpty() ? LenderGap.NOT_LINKED : LenderGap.PARTICULARS_NOT_ON_FILE,
                            entryIds.houseName(house)));
                }
            }
        }
        return unsupported;
    }

    /**
     * A sentence for each of {@link #unsupportedLoans}, the loan named by the day it was taken; none when every one has them.
     *
     * @param sentence the year's evidence sentence for a code
     */
    List<String> lendersLacking(EnteredFacts facts, UnaryOperator<String> sentence) {
        return unsupportedLoans(facts).stream().map(loan -> sentence.apply(switch (loan.gap()) {
            case NOT_LINKED -> "LENDER_NOT_LINKED";
            case PARTICULARS_NOT_ON_FILE -> "LENDER_NOT_ON_FILE_FOR";
        }).replace("{on}", DAY_MONTH_YEAR.format(loan.borrowedOn()))).toList();
    }

    private boolean isTenancySupported(int tenancy) {
        List<String> landlords = links.landlordsOf(entryIds.tenancyId(tenancy));
        return !landlords.isEmpty() && landlordsOnFile.containsAll(landlords);
    }

    private boolean isLoanSupported(int house, int loan) {
        List<String> lenders = links.lendersOf(entryIds.houseId(house), entryIds.loanId(house, loan));
        return !lenders.isEmpty() && lendersOnFile.containsAll(lenders);
    }
}
