package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What the taxpayer entered, as the engine will read it.
 *
 * <h2>A declared seam, filled one income item at a time</h2>
 *
 * <p>Decision <b>D-026</b>, and this needs stating plainly rather than being discovered later.
 * {@code DR 23} A3 gives {@code EngineInputs} a {@code DraftInputs entered} component.
 * {@code DraftInputs} ({@code 11-filing-drafts.md} F4) is {@code tax.planning}'s, so the engine may
 * not hold it (decision <b>D-024</b>) — and its own components, {@code Employment},
 * {@code HouseProperty}, {@code OtherSourceItem}, {@code DeclaredClaim}, {@code ProofOfClaim} and
 * {@code EntryProvenance}, are named in that one code block and <b>nowhere else in the design or
 * the backlog</b>. No item produces them. {@code Employment} alone — "incl. periods and revisions"
 * — is the whole per-period machinery {@code 13-edge-cases.md} R-11 describes.
 *
 * <p>A faithful projection is therefore the entire income-side domain model, which Phases 5 to 9
 * build. This record is the <b>seam it grows into</b>: each field arrives with the income item that
 * needs it, the way {@code CapShape} and {@code NodeValue} grew (rule B2).
 *
 * <h2>Why declare it empty rather than leave it out</h2>
 *
 * <p>Because the two are not the same, and the difference is a wrong number. Blocker <b>B-003</b>
 * turned on a component being <i>absent</i> from {@code EngineInputs}: the fingerprint
 * ({@code W-038}) is the cache key, so an absent component is an input the key cannot see, and two
 * computations differing only in it would collide. A component that is declared and thin is in the
 * key, and A3's own inference requires the fingerprint to be derived structurally — <i>"a field
 * added to {@code EngineInputs} is in the key automatically, which is the only way that invariant
 * survives"</i> — so every field added here enters the key without anyone remembering to add it.
 *
 * <p>The first field arrived with the component partition (D-090): the employments, each with its
 * pay lines. The homes occupied arrived with HRA (D-099), the journeys on leave with LTA (D-100), how each
 * allowance was used with the allowance exemptions (D-101), a disabled employee's transport claim with its
 * exemption (D-102), the retirement and termination payments with their deductions (D-103), the accommodation
 * employers provide with its perquisite (D-111), medical treatment abroad with its exclusion (D-112), the vehicles
 * with the car perquisite (D-113), meals and gifts with theirs (D-117), loans with
 * theirs (D-118), the cost-based benefits and assets with theirs (D-119), household services, utilities and
 * education with theirs (D-120), share allotments with theirs (D-121), employer
 * retirement contributions with the aggregate charge (D-126), the funds' history with the accretion on the
 * excess (D-127), a recognised fund's interest with its charge above the notified rate (D-151), the Chapter VIII
 * payments with the deductions (D-132), life policies with their premiums' share (D-134), health payments with
 * 80D (D-136), disabled dependants' support and specified-disease treatment with 80DD and 80DDB (D-138), loan
 * interest with 80E–80EEB (D-139), the Agniveer Corpus Fund with s.16(l) and s.125 (D-140), the rent declaration
 * with s.134 (D-141), donations with s.133 (D-142), the houses owned with income from house property (D-155), the items of income from other
 * sources with that head (D-194), the person's own provident fund accounts with their taxable interest
 * (D-198), the gifts received with the charge on them (D-201), business-trust holdings with their specified sums
 * (D-203), life-policy receipts with their exclusion and charge (D-205), the policies claimed exempt earlier for
 * the aggregate premium limit (D-207), the order the assessee elects for set-off with its election (D-221), the
 * reinvestments into a residential house with their exemption (W-088i), the shares of salary received in arrears or in
 * advance with the relief for them (W-089a). Every
 * later income item adds the field it reads, and the fingerprint sees it unasked.
 *
 * @param employments each employment in the tax year, in the order entered
 * @param tenancies each home occupied in the tax year, in the order entered
 * @param leaveTravel each journey on leave claimed in the tax year, in the order entered
 * @param allowanceUses how each allowance was used, for its exemption, in the order entered
 * @param disabledTransport the transport allowance exemption claimed for a disability, if any
 * @param retirementPayments each retirement or termination payment and the entry it falls under, in the order
 *     entered
 * @param accommodations each residential accommodation an employer provided, in the order entered
 * @param medicalTreatmentAbroad each claim of medical treatment abroad an employer paid for, in the order entered
 * @param vehicles each vehicle an employer provided or ran at its cost, in the order entered
 * @param meals each set of meals of one value an employer provided, in the order entered
 * @param gifts each gift, voucher or token an employer gave, in the order entered
 * @param loans each interest-free or concessional loan from an employer, in the order entered
 * @param expenseBenefits each expenditure an employer met that Table IV values at its amount, in the order entered
 * @param assetsLent each movable asset of an employer the employee used, in the order entered
 * @param assetsTransferred each movable asset an employer transferred to the employee, in the order entered
 * @param householdBenefits each service, utility, education fee or carrier's journey, in the order entered
 * @param childEducation each child's education in the employer's institution or free by employment, in order
 * @param shareAllotments each allotment of specified securities or sweat equity, in the order entered
 * @param employerContributions each employer contribution to a retirement fund in the year, in the order entered
 * @param retirementFundHistory the earlier years' excess and the funds' income and balances, for the accretion on
 *     the excess, if entered
 * @param recognisedFundInterest each recognised provident fund's interest credited in the year and its rate, in
 *     the order entered
 * @param qualifyingPayments each sum paid that Chapter VIII lets the payer deduct, other than pay lines, in order
 * @param lifeInsurancePolicies each life policy whose premium was paid in the year, in the order entered
 * @param healthPayments each payment for health under s.126, in the order entered
 * @param disabledDependantSupport each disabled dependant supported under s.127, in the order entered
 * @param specifiedDiseaseTreatment each specified-disease treatment paid for under s.128, in the order entered
 * @param educationLoanInterest each education loan's interest paid under s.129, in the order entered
 * @param purposeLoanInterest each house or electric-vehicle loan's interest under s.130–132, in the order entered
 * @param agniveerCorpusFund the Agniveer Corpus Fund account, if the assessee is an Agniveer
 * @param rentDeclaration the Form No. 31 declaration claiming s.134 on the tenancies' rent, if made
 * @param donations each sum donated under s.133, in the order entered
 * @param houseProperties each building or appurtenant land owned, for income from house property, in the order
 *     entered
 * @param otherSourceItems each item of income from other sources, in the order entered
 * @param providentFundAccounts each provident fund the person contributed to, for its taxable interest, in the order
 *     entered
 * @param giftsReceived each sum or property received without or for inadequate consideration, in the order entered
 * @param businessTrustUnits each holding of a business trust's units, for its specified sum, in the order entered
 * @param lifePolicyReceipts each sum received under a life insurance policy, in the order entered
 * @param claimedLifePolicies each capped policy whose consideration was claimed exempt in an earlier tax year
 * @param absorptionOrder the order in which the heads absorb a loss, if the assessee elects one (S2 s.109(1); 1961
 *     s.71; D-221) — each head once
 * @param houseReinvestments each capital gain put into a residential house, for the exemption (S2 s.86; 1961 s.54F;
 *     W-088i), in the order entered
 * @param additionalSalaryShares each share of salary or family pension received in arrears or in advance that belongs to
 *     another tax year, for the relief (2025 s.157(1); Rules 2026 r.73(1) Table Sl. 1; W-089a), in the order entered
 * @param lumpSumReceipts each gratuity, compensation on termination or commuted pension received this year, for the relief
 *     at the earlier years' average rate (2025 s.157(1); Rules 2026 r.73(1) Table Sl. 2 – 5; W-089a1), in the order entered
 * @param houseReinvestmentChargeBacks each house-reinvestment exemption an earlier year allowed and an event of this year
 *     may charge back (2025 s.86(6), (7); 1961 s.54F(2), (3); W-088i3), in the order entered
 * @param providentFundPayouts each recognised provident fund balance that became payable in the year because the
 *     employment ended (2025 Schedule XI Part A para 8; 1961 Fourth Schedule Part A r.8; W-460), in the order entered
 * @param derivativeResults each broker's result for the year from futures and options (2025 s.66(31)(a); 1961 s.43(5)
 *     proviso (d); W-622a), in the order entered
 * @param incomeOfOthers income another person received that is included on this draft
 */
public record EnteredFacts(
        List<Employment> employments,
        List<Tenancy> tenancies,
        List<Journey> leaveTravel,
        List<AllowanceUse> allowanceUses,
        Optional<DisabledTransportClaim> disabledTransport,
        List<RetirementPayment> retirementPayments,
        List<EmployerAccommodation> accommodations,
        List<MedicalTreatmentAbroad> medicalTreatmentAbroad,
        List<EmployerVehicle> vehicles,
        List<EmployerMeals> meals,
        List<EmployerGift> gifts,
        List<EmployerLoan> loans,
        List<EmployerExpenseBenefit> expenseBenefits,
        List<EmployerAssetUse> assetsLent,
        List<EmployerAssetTransfer> assetsTransferred,
        List<EmployerHouseholdBenefit> householdBenefits,
        List<EmployerChildEducation> childEducation,
        List<EmployerShareAllotment> shareAllotments,
        List<EmployerFundContribution> employerContributions,
        Optional<RetirementFundHistory> retirementFundHistory,
        List<RecognisedFundInterest> recognisedFundInterest,
        List<QualifyingPayment> qualifyingPayments,
        List<LifeInsurancePolicy> lifeInsurancePolicies,
        List<HealthPayment> healthPayments,
        List<DisabledDependantSupport> disabledDependantSupport,
        List<SpecifiedDiseaseTreatment> specifiedDiseaseTreatment,
        List<EducationLoanInterest> educationLoanInterest,
        List<PurposeLoanInterest> purposeLoanInterest,
        Optional<AgniveerCorpusFund> agniveerCorpusFund,
        Optional<RentDeclaration> rentDeclaration,
        List<Donation> donations,
        List<HouseProperty> houseProperties,
        List<OtherSourceItem> otherSourceItems,
        List<ProvidentFundAccount> providentFundAccounts,
        List<GiftReceived> giftsReceived,
        List<BusinessTrustUnits> businessTrustUnits,
        List<LifePolicyReceipt> lifePolicyReceipts,
        List<ClaimedPolicy> claimedLifePolicies,
        Optional<List<HeadCode>> absorptionOrder,
        List<HouseReinvestment> houseReinvestments,
        List<AdditionalSalaryShare> additionalSalaryShares,
        List<LumpSumReceipt> lumpSumReceipts,
        List<HouseReinvestmentChargeBack> houseReinvestmentChargeBacks,
        @OmittedFromFingerprintWhenEmpty List<ProvidentFundPayout> providentFundPayouts,
        @OmittedFromFingerprintWhenEmpty List<DerivativeResult> derivativeResults,
        @OmittedFromFingerprintWhenEmpty List<IncomeOfAnother> incomeOfOthers) {

    public EnteredFacts {
        requireOptional(disabledTransport, "disabledTransport");
        requireOptional(agniveerCorpusFund, "agniveerCorpusFund");
        requireOptional(rentDeclaration, "rentDeclaration");
        requireOptional(retirementFundHistory, "retirementFundHistory");
        employments = copied(employments, "employments");
        tenancies = copied(tenancies, "tenancies");
        leaveTravel = copied(leaveTravel, "leaveTravel");
        allowanceUses = copied(allowanceUses, "allowanceUses");
        retirementPayments = copied(retirementPayments, "retirementPayments");
        accommodations = copied(accommodations, "accommodations");
        medicalTreatmentAbroad = copied(medicalTreatmentAbroad, "medicalTreatmentAbroad");
        vehicles = copied(vehicles, "vehicles");
        meals = copied(meals, "meals");
        gifts = copied(gifts, "gifts");
        loans = copied(loans, "loans");
        expenseBenefits = copied(expenseBenefits, "expenseBenefits");
        assetsLent = copied(assetsLent, "assetsLent");
        assetsTransferred = copied(assetsTransferred, "assetsTransferred");
        householdBenefits = copied(householdBenefits, "householdBenefits");
        childEducation = copied(childEducation, "childEducation");
        shareAllotments = copied(shareAllotments, "shareAllotments");
        employerContributions = copied(employerContributions, "employerContributions");
        recognisedFundInterest = copied(recognisedFundInterest, "recognisedFundInterest");
        qualifyingPayments = copied(qualifyingPayments, "qualifyingPayments");
        lifeInsurancePolicies = copied(lifeInsurancePolicies, "lifeInsurancePolicies");
        healthPayments = copied(healthPayments, "healthPayments");
        disabledDependantSupport = copied(disabledDependantSupport, "disabledDependantSupport");
        specifiedDiseaseTreatment = copied(specifiedDiseaseTreatment, "specifiedDiseaseTreatment");
        educationLoanInterest = copied(educationLoanInterest, "educationLoanInterest");
        purposeLoanInterest = copied(purposeLoanInterest, "purposeLoanInterest");
        donations = copied(donations, "donations");
        houseProperties = copied(houseProperties, "houseProperties");
        otherSourceItems = copied(otherSourceItems, "otherSourceItems");
        providentFundAccounts = copied(providentFundAccounts, "providentFundAccounts");
        giftsReceived = copied(giftsReceived, "giftsReceived");
        businessTrustUnits = copied(businessTrustUnits, "businessTrustUnits");
        lifePolicyReceipts = copied(lifePolicyReceipts, "lifePolicyReceipts");
        claimedLifePolicies = copied(claimedLifePolicies, "claimedLifePolicies");
        absorptionOrder = elected(absorptionOrder);
        houseReinvestments = copied(houseReinvestments, "houseReinvestments");
        additionalSalaryShares = copied(additionalSalaryShares, "additionalSalaryShares");
        requireOneShareEachYear(additionalSalaryShares);
        lumpSumReceipts = copied(lumpSumReceipts, "lumpSumReceipts");
        houseReinvestmentChargeBacks = copied(houseReinvestmentChargeBacks, "houseReinvestmentChargeBacks");
        providentFundPayouts = copied(providentFundPayouts, "providentFundPayouts");
        derivativeResults = copied(derivativeResults, "derivativeResults");
        incomeOfOthers = copied(incomeOfOthers, "incomeOfOthers");
    }

    private static void requireOptional(Optional<?> value, String field) {
        if (value == null) {
            throw new IllegalArgumentException("EnteredFacts." + field + " may not be null; pass Optional.empty() where there is none");
        }
    }

    /** An immutable copy of the elected order, refusing a missing one and a head named twice. */
    private static Optional<List<HeadCode>> elected(Optional<List<HeadCode>> absorptionOrder) {
        if (absorptionOrder == null) {
            throw new IllegalArgumentException(
                    "EnteredFacts.absorptionOrder may not be null; pass Optional.empty() where none is elected");
        }
        Optional<List<HeadCode>> copy = absorptionOrder.map(order -> copied(order, "absorptionOrder"));
        if (copy.isPresent() && new HashSet<>(copy.get()).size() != copy.get().size()) {
            throw new IllegalArgumentException("An elected absorption order names each head once, but was " + copy.get());
        }
        return copy;
    }

    /** An immutable copy of an entered list, refusing a missing one: an absent list is entered as an empty one. */
    /** Form No. 39 attributes the additional salary to each tax year once (row 3(i)); a year entered twice is a mistake. */
    private static void requireOneShareEachYear(List<AdditionalSalaryShare> shares) {
        Set<TaxYearId> seen = new HashSet<>();
        shares.forEach(share -> {
            if (!seen.add(share.relatesTo())) {
                throw new IllegalArgumentException("Additional salary is attributed to " + share.relatesTo().label()
                        + " twice; enter one share for each tax year");
            }
        });
    }

    private static <T> List<T> copied(List<T> entered, String field) {
        if (entered == null) {
            throw new IllegalArgumentException(
                    "EnteredFacts." + field + " may not be null; pass an empty list where there are none");
        }
        return List.copyOf(entered);
    }

    /** Nothing entered. */
    public static EnteredFacts none() {
        return new EnteredFacts(List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** The same facts, the houses relabelled by the house election (D-230). */
    public EnteredFacts withHouseProperties(List<HouseProperty> houses) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houses, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts, with only {@code items} of other-source income — how the deferment relief leaves later income out. */
    public EnteredFacts withOtherSourceItems(List<OtherSourceItem> items) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, items, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** Keep the attribution of each remaining item when projecting a year without some income. */
    public EnteredFacts withIncomeOfOthers(List<IncomeOfAnother> entries) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, entries);
    }

    /** The same facts, with {@code order} elected for set-off — how an election's choice enters a computation. */
    public EnteredFacts withAbsorptionOrder(List<HeadCode> order) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, Optional.of(order),
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts, with the capital gains put into residential houses — how a reinvestment claim enters a run. */
    public EnteredFacts withHouseReinvestments(List<HouseReinvestment> reinvestments) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder, reinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts, with earlier years' house-reinvestment exemptions an event of this year may charge back (W-088i3). */
    public EnteredFacts withHouseReinvestmentChargeBacks(List<HouseReinvestmentChargeBack> chargeBacks) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder, houseReinvestments,
                additionalSalaryShares, lumpSumReceipts, chargeBacks, providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts, with salary received in arrears or in advance attributed to the years it belongs to (W-089a). */
    public EnteredFacts withAdditionalSalaryShares(List<AdditionalSalaryShare> shares) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, shares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts, the pay reallocated — how the optimiser's candidate allocation enters a run (W-238a). */
    public EnteredFacts withEmployments(List<Employment> reallocated) {
        return new EnteredFacts(reallocated, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the qualifying payments replaced — how a deduction's room is priced (W-114a, D-666). */
    public EnteredFacts withQualifyingPayments(List<QualifyingPayment> payments) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, payments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the health payments replaced — how a health deduction's room is priced (W-114c, D-668). */
    public EnteredFacts withHealthPayments(List<HealthPayment> payments) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, payments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with donations replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withDonations(List<Donation> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest,
                purposeLoanInterest, agniveerCorpusFund, rentDeclaration, replaced, houseProperties,
                otherSourceItems, providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts,
                claimedLifePolicies, absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with education-loan interest replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withEducationLoanInterest(List<EducationLoanInterest> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, disabledDependantSupport, specifiedDiseaseTreatment, replaced, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems,
                providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies,
                absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with purpose-loan interest replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withPurposeLoanInterest(List<PurposeLoanInterest> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, replaced,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems,
                providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies,
                absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the support of a dependant with disability replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withDisabledDependantSupport(List<DisabledDependantSupport> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, replaced, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems,
                providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies,
                absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with specified-disease treatment replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withSpecifiedDiseaseTreatment(List<SpecifiedDiseaseTreatment> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, disabledDependantSupport, replaced, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems,
                providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies,
                absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the Agniveer fund replaced — how evidence held is measured against them (W-119b1). */
    public EnteredFacts withAgniveerCorpusFund(Optional<AgniveerCorpusFund> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies,
                healthPayments, disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest,
                purposeLoanInterest, replaced, rentDeclaration, donations, houseProperties, otherSourceItems,
                providentFundAccounts, giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies,
                absorptionOrder, houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the homes replaced — how rent's worth is measured (W-115, D-670). */
    public EnteredFacts withTenancies(List<Tenancy> homes) {
        return new EnteredFacts(employments, homes, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the leave-travel journeys replaced — how what evidence supports is measured (W-119c). */
    public EnteredFacts withLeaveTravel(List<Journey> journeys) {
        return new EnteredFacts(employments, tenancies, journeys, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the Form No. 31 declaration replaced — how s.134's worth is measured (W-115, D-670). */
    public EnteredFacts withRentDeclaration(Optional<RentDeclaration> declaration) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, declaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the employer contributions replaced — what the optimiser prices a fund move on (W-238c). */
    public EnteredFacts withEmployerContributions(List<EmployerFundContribution> reallocated) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, shareAllotments, reallocated,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /** The same facts with the share allotments replaced — the employer's year without the shares it defers tax on (W-459). */
    public EnteredFacts withShareAllotments(List<EmployerShareAllotment> replaced) {
        return new EnteredFacts(employments, tenancies, leaveTravel, allowanceUses, disabledTransport, retirementPayments,
                accommodations, medicalTreatmentAbroad, vehicles, meals, gifts, loans, expenseBenefits, assetsLent,
                assetsTransferred, householdBenefits, childEducation, replaced, employerContributions,
                retirementFundHistory, recognisedFundInterest, qualifyingPayments, lifeInsurancePolicies, healthPayments,
                disabledDependantSupport, specifiedDiseaseTreatment, educationLoanInterest, purposeLoanInterest,
                agniveerCorpusFund, rentDeclaration, donations, houseProperties, otherSourceItems, providentFundAccounts,
                giftsReceived, businessTrustUnits, lifePolicyReceipts, claimedLifePolicies, absorptionOrder,
                houseReinvestments, additionalSalaryShares, lumpSumReceipts, houseReinvestmentChargeBacks,
                providentFundPayouts, derivativeResults, incomeOfOthers);
    }

    /**
     * The entries a following year would hold if the person's pay, homes, loans and payments stayed as they are (W-965): each day a home was
     * occupied or an income received falls a year later, and what happened once is left out ({@link #heldOnce}).
     */
    public EnteredFacts aYearOn() {
        return new EnteredFacts(withoutRetirementPay(), tenancies.stream().map(Tenancy::aYearOn).toList(), List.of(), allowanceUses,
                disabledTransport, List.of(), accommodations, List.of(), vehicles, meals, gifts, loans, expenseBenefits, assetsLent, List.of(),
                householdBenefits, childEducation, List.of(), employerContributions, Optional.empty(), recognisedFundInterest,
                qualifyingPayments, lifeInsurancePolicies, healthPayments, disabledDependantSupport, specifiedDiseaseTreatment,
                educationLoanInterest, purposeLoanInterest, agniveerCorpusFund, rentDeclaration, donations, houseProperties,
                otherSourceItems.stream().map(OtherSourceItem::aYearOn).toList(), providentFundAccounts, List.of(), businessTrustUnits,
                List.of(), claimedLifePolicies, absorptionOrder, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                incomeOfOthers.stream().map(IncomeOfAnother::aYearOn).toList());
    }

    /** What of these entries {@link #aYearOn} leaves out, in words; none where nothing entered happened once. */
    public List<String> heldOnce() {
        Map<String, Boolean> entered = new LinkedHashMap<>();
        entered.put("Journeys on leave", !leaveTravel.isEmpty());
        entered.put("Pay on retiring or leaving a job", !retirementPayments.isEmpty() || !lumpSumReceipts.isEmpty());
        entered.put("Medical treatment abroad paid by an employer", !medicalTreatmentAbroad.isEmpty());
        entered.put("Assets an employer transferred", !assetsTransferred.isEmpty());
        entered.put("Shares an employer allotted", !shareAllotments.isEmpty());
        entered.put("Earlier years' excess in retirement funds", retirementFundHistory.isPresent());
        entered.put("Gifts received", !giftsReceived.isEmpty());
        entered.put("Money received from a life policy", !lifePolicyReceipts.isEmpty());
        entered.put("Gains put into a house", !houseReinvestments.isEmpty() || !houseReinvestmentChargeBacks.isEmpty());
        entered.put("Salary arrears and advances", !additionalSalaryShares.isEmpty());
        entered.put("A provident fund balance paid out", !providentFundPayouts.isEmpty());
        entered.put("Futures and options results", !derivativeResults.isEmpty());
        return entered.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).toList();
    }

    /** Each employment without the pay lines its retirement payments were entered as. */
    private List<Employment> withoutRetirementPay() {
        return IntStream.range(0, employments.size()).mapToObj(index -> {
            Employment employment = employments.get(index);
            Set<ComponentCode> paidOnce = retirementPayments.stream().filter(payment -> payment.employment() == index)
                    .map(RetirementPayment::component).collect(Collectors.toSet());
            return new Employment(employment.components().stream().filter(line -> !paidOnce.contains(line.code())).toList(),
                    employment.termsIncludeDearnessAllowance(), employment.employerKind(),
                    employment.dearnessAllowanceCountsForRetirement(), employment.companyEmployer());
        }).toList();
    }
}
