package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * What a rule says an amount <em>is</em>, as one of a closed set of shapes (D-091).
 *
 * <p>The Acts define as well as limit: "salary includes …" (S2 s.16) sets what gross salary is made of, and
 * is none of a limit, a relief, a rounding or a condition. Holding it as a shape on a rule row gives it what
 * only a row has — a version per year, provenance, a line in the trace, and a rule for components to feed —
 * while its content stays data. A new kind of definition is a new class and a new permit.
 */
public sealed interface RuleDefinition permits HeadTotal, SalaryBase, JourneysPerCalendarBlock,
        DisabledTransportLimit, CommutedPensionShare, IndexByYear, ExcludedAssets, LoweringParticulars, EvidencedClaims, DeferredTaxPeriod, DayWindow,
        PremiumShareBands, TaxYearSpan, SanctionedLoanLimit, CashPaymentLimit, OwnResidenceHouses,
        OwnResidenceInterestLimit, DisallowanceBasis, ParticularsThreshold, FamilyPensionShare,
        ProvidentFundThreshold, GiftThreshold, PolicyPremiumLimits, SurvivingChildrenLimit,
        AbsorptionOrder, CapitalGainsAbsorptionOrder, SpecialRateShortfallOrder, RatesByTransferDate, LossCarryForward, BucketPart,
        SttChargeability, ShortTermHoldingPeriod, DeemedShortTerm, CapitalGainsParts, SalaryAveragingPeriod, EarlierYearsAverage, VehiclePath, WearAndTear, ChargeDeduction,
        IndexedCost, ExemptReinvestment, ChargeBackPeriods, NotModelledProvision, DeemedConsideration, CostOfImprovement, FairMarketValueOption, GrandfatheredCost, PreviousOwnerModes, PreviousOwnerValue, TaxedOnReceipt, LiquidationValue, AgeOfMajority, GiverTaxedGifts, AdvanceTaxLiability, InstalmentSchedule, DefermentInterest,
        MonthlyInterest, AdvanceShortfallInterest, InterestCalculation, LateReturnFee, RefundInterest, LegalReview, DerivedOtherSource, PayoutDeduction,
        ReturnDueDates, RevisedReturnFee {
}
