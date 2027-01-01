package com.thiru.wealthlens.tax.engine.rules.json;

import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.AbsorptionOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.AdvanceShortfallInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.AdvanceTaxLiability;
import com.thiru.wealthlens.tax.engine.rules.definition.AgeOfMajority;
import com.thiru.wealthlens.tax.engine.rules.definition.BucketPart;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsAbsorptionOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsParts;
import com.thiru.wealthlens.tax.engine.rules.definition.CashPaymentLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeBackPeriods;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeduction;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeductionLimb;
import com.thiru.wealthlens.tax.engine.rules.definition.CommutedPensionShare;
import com.thiru.wealthlens.tax.engine.rules.definition.CostOfImprovement;
import com.thiru.wealthlens.tax.engine.rules.definition.DayWindow;
import com.thiru.wealthlens.tax.engine.rules.definition.DearnessAllowanceTest;
import com.thiru.wealthlens.tax.engine.rules.definition.DeemedConsideration;
import com.thiru.wealthlens.tax.engine.rules.definition.DeemedShortTerm;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.DeferredTaxPeriod;
import com.thiru.wealthlens.tax.engine.rules.definition.DerivedOtherSource;
import com.thiru.wealthlens.tax.engine.rules.definition.DisabledTransportLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.DisallowanceBasis;
import com.thiru.wealthlens.tax.engine.rules.definition.EarlierYearsAverage;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaim;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaims;
import com.thiru.wealthlens.tax.engine.rules.definition.ExcludedAssets;
import com.thiru.wealthlens.tax.engine.rules.definition.ExemptReinvestment;
import com.thiru.wealthlens.tax.engine.rules.definition.FairMarketValueOption;
import com.thiru.wealthlens.tax.engine.rules.definition.FamilyPensionShare;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.definition.GiftAggregation;
import com.thiru.wealthlens.tax.engine.rules.definition.GiftThreshold;
import com.thiru.wealthlens.tax.engine.rules.definition.GiverTaxedGifts;
import com.thiru.wealthlens.tax.engine.rules.definition.GrandfatheredCost;
import com.thiru.wealthlens.tax.engine.rules.definition.HeadTotal;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexByYear;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexedCost;
import com.thiru.wealthlens.tax.engine.rules.definition.InstalmentSchedule;
import com.thiru.wealthlens.tax.engine.rules.definition.InterestCalculation;
import com.thiru.wealthlens.tax.engine.rules.definition.JourneysPerCalendarBlock;
import com.thiru.wealthlens.tax.engine.rules.definition.LateReturnFee;
import com.thiru.wealthlens.tax.engine.rules.definition.LegalReview;
import com.thiru.wealthlens.tax.engine.rules.definition.LiquidationValue;
import com.thiru.wealthlens.tax.engine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.tax.engine.rules.definition.LoweringParticulars;
import com.thiru.wealthlens.tax.engine.rules.definition.MonthlyInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.MovableAssetKind;
import com.thiru.wealthlens.tax.engine.rules.definition.NotModelledProvision;
import com.thiru.wealthlens.tax.engine.rules.definition.OwnResidenceHouses;
import com.thiru.wealthlens.tax.engine.rules.definition.OwnResidenceInterestLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.ParticularsThreshold;
import com.thiru.wealthlens.tax.engine.rules.definition.PayoutDeduction;
import com.thiru.wealthlens.tax.engine.rules.definition.PolicyIssueWindow;
import com.thiru.wealthlens.tax.engine.rules.definition.PolicyPremiumLimits;
import com.thiru.wealthlens.tax.engine.rules.definition.PremiumShareBands;
import com.thiru.wealthlens.tax.engine.rules.definition.PreviousOwnerModes;
import com.thiru.wealthlens.tax.engine.rules.definition.PreviousOwnerValue;
import com.thiru.wealthlens.tax.engine.rules.definition.ProvidentFundThreshold;
import com.thiru.wealthlens.tax.engine.rules.definition.RatesByTransferDate;
import com.thiru.wealthlens.tax.engine.rules.definition.RefundInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates;
import com.thiru.wealthlens.tax.engine.rules.definition.RevisedReturnFee;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinition;
import com.thiru.wealthlens.tax.engine.rules.definition.SalaryAveragingPeriod;
import com.thiru.wealthlens.tax.engine.rules.definition.SalaryBase;
import com.thiru.wealthlens.tax.engine.rules.definition.SanctionedLoanLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.ShortTermHoldingPeriod;
import com.thiru.wealthlens.tax.engine.rules.definition.SpecialRateShortfallOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.SttChargeability;
import com.thiru.wealthlens.tax.engine.rules.definition.SurvivingChildrenLimit;
import com.thiru.wealthlens.tax.engine.rules.definition.TaxYearSpan;
import com.thiru.wealthlens.tax.engine.rules.definition.TaxedOnReceipt;
import com.thiru.wealthlens.tax.engine.rules.definition.TransportDisability;
import com.thiru.wealthlens.tax.engine.rules.definition.VehicleComputation;
import com.thiru.wealthlens.tax.engine.rules.definition.VehiclePath;
import com.thiru.wealthlens.tax.engine.rules.definition.WearAndTear;
import com.thiru.wealthlens.tax.engine.rules.definition.WearAndTearMethod;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * A rule's definition (D-091): what it says an amount is — a head's total, a salary base, a share, a threshold, an
 * order. Read from the tagged union keyed on {@code "type"}, each failure naming the path.
 */
public final class DefinitionJson {

    private DefinitionJson() {
    }

    /** A rule's definition (D-091): what it says an amount is. */
    public static RuleDefinition definition(JsonNode node, String path) {
        String tag = PackJson.tag(
                node, path, "HeadTotal", "SalaryBase", "JourneysPerCalendarBlock", "DisabledTransportLimit",
                "CommutedPensionShare", "IndexByYear", "ExcludedAssets", "LoweringParticulars", "EvidencedClaims", "DeferredTaxPeriod", "DayWindow", "PremiumShareBands", "TaxYearSpan", "SanctionedLoanLimit",
                "CashPaymentLimit", "OwnResidenceHouses", "OwnResidenceInterestLimit", "DisallowanceBasis",
                "ParticularsThreshold", "DerivedOtherSource", "PayoutDeduction", "FamilyPensionShare", "ProvidentFundThreshold", "GiftThreshold", "PolicyPremiumLimits",
                "SurvivingChildrenLimit", "AbsorptionOrder", "CapitalGainsAbsorptionOrder",
                "SpecialRateShortfallOrder", "RatesByTransferDate", "LossCarryForward", "BucketPart", "SttChargeability", "ShortTermHoldingPeriod",
                "DeemedShortTerm", "CapitalGainsParts", "SalaryAveragingPeriod", "EarlierYearsAverage", "VehiclePath", "WearAndTear", "ChargeDeduction",
                "IndexedCost", "ExemptReinvestment", "ChargeBackPeriods", "NotModelledProvision", "LegalReview", "DeemedConsideration", "CostOfImprovement", "FairMarketValueOption", "GrandfatheredCost", "PreviousOwnerModes", "PreviousOwnerValue", "TaxedOnReceipt", "LiquidationValue", "AgeOfMajority", "GiverTaxedGifts", "AdvanceTaxLiability", "InstalmentSchedule",
                "DefermentInterest", "MonthlyInterest", "AdvanceShortfallInterest", "InterestCalculation", "LateReturnFee",
                "RefundInterest", "ReturnDueDates", "RevisedReturnFee");
        return switch (tag) {
            case "HeadTotal" -> {
                HeadCode head = PackJson.enumValue(node, "head", path, HeadCode.class);
                yield PackJson.construct(path, () -> new HeadTotal(head));
            }
            case "SalaryBase" -> PackJson.construct(path, () -> new SalaryBase(
                    PackJson.enumValue(node, "dearnessAllowance", path, DearnessAllowanceTest.class)));
            case "JourneysPerCalendarBlock" -> PackJson.construct(path, () -> new JourneysPerCalendarBlock(
                    PackJson.integer(node, "journeys", path), PackJson.integer(node, "calendarYears", path),
                    PackJson.integer(node, "blocksCommence", path)));
            case "DisabledTransportLimit" -> disabledTransportLimit(node, path);
            case "CommutedPensionShare" -> PackJson.construct(path, () -> new CommutedPensionShare(
                    PackJson.integer(node, "oneOverWhereGratuityReceived", path),
                    PackJson.integer(node, "oneOverOtherwise", path)));
            case "FamilyPensionShare", "DerivedOtherSource", "PayoutDeduction" -> otherSourcesDefinition(tag, node, path);
            case "ProvidentFundThreshold" -> PackJson.construct(path, () -> new ProvidentFundThreshold(
                    PackJson.money(node, "withoutEmployerContribution", path), PackJson.money(node, "otherwise", path)));
            case "IndexByYear", "IndexedCost", "ExemptReinvestment", "ChargeBackPeriods", "NotModelledProvision", "LegalReview",
                    "DeemedShortTerm", "DeemedConsideration", "CostOfImprovement", "FairMarketValueOption", "PreviousOwnerModes",
                    "PreviousOwnerValue", "TaxedOnReceipt", "LiquidationValue" ->
                    capitalGainsDefinition(tag, node, path);
            case "DayWindow", "DeferredTaxPeriod", "AgeOfMajority", "GiverTaxedGifts", "GrandfatheredCost", "ReturnDueDates", "RevisedReturnFee",
                    "RatesByTransferDate" -> periodDefinition(tag, node, path);
            case "DisallowanceBasis" -> PackJson.construct(path, () -> new DisallowanceBasis(
                    new DisallowanceSetId(PackJson.text(node, "set", path))));
            case "ExcludedAssets" -> {
                List<MovableAssetKind> kinds = PackJson.array(node, "kinds", path,
                        e -> constant(e.node().asString(), e.path(), MovableAssetKind.class));
                yield PackJson.construct(path, () -> new ExcludedAssets(Set.copyOf(kinds)));
            }
            default -> chapterEightDefinition(tag, node, path);
        };
    }

    /**
     * The Chapter VIII deductions' definitions, other sources' gift and life-policy limits, the leave travel
     * concession's children limit and where a charge stands in a capital gain (W-162a) — apart only to keep each switch
     * within the complexity limit.
     */
    private static RuleDefinition otherSourcesDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "FamilyPensionShare" -> PackJson.construct(path, () -> new FamilyPensionShare(
                    PackJson.integer(node, "oneOver", path), PackJson.money(node, "limit", path)));
            case "DerivedOtherSource" -> PackJson.construct(path, () -> new DerivedOtherSource(
                    PackJson.text(node, "kind", path), PackJson.rate(node, "percent", path)));
            case "PayoutDeduction" -> PackJson.construct(path, () -> new PayoutDeduction(
                    PackJson.rate(node, "percent", path), PackJson.money(node, "fromAggregate", path)));
            default -> throw unreachable(tag, path);
        };
    }

    private static RuleDefinition chapterEightDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "PremiumShareBands" -> PackJson.construct(path, () -> new PremiumShareBands(PackJson.array(
                    node, "bands", path, band -> new PremiumShareBands.Band(new PolicyIssueWindow(
                            PackJson.optionalDate(band.node(), "from", path),
                            PackJson.optionalDate(band.node(), "to", path),
                            PackJson.bool(band.node(), "onlyCoveringDisabilityOrDisease", path)),
                            PackJson.rate(band.node(), "percent", path)))));
            case "GiftThreshold" -> PackJson.construct(path, () -> new GiftThreshold(PackJson.money(node, "exceeds", path),
                    PackJson.optionalRate(node, "considerationSharePercent", path),
                    PackJson.enumValue(node, "aggregation", path, GiftAggregation.class)));
            case "PolicyPremiumLimits" -> PackJson.construct(path, () -> new PolicyPremiumLimits(
                    PackJson.date(node, "unitLinkedFrom", path), PackJson.money(node, "unitLinkedLimit", path),
                    PackJson.date(node, "otherFrom", path), PackJson.money(node, "otherLimit", path),
                    PackJson.optionalDate(node, "ifscIssuedFrom", path)));
            case "SurvivingChildrenLimit" -> PackJson.construct(path, () -> new SurvivingChildrenLimit(
                    PackJson.integer(node, "children", path), PackJson.date(node, "exceptBornBefore", path)));
            case "TaxYearSpan" -> PackJson.construct(path, () -> new TaxYearSpan(
                    PackJson.integer(node, "succeedingYears", path)));
            case "SanctionedLoanLimit" -> PackJson.construct(path, () -> new SanctionedLoanLimit(
                    PackJson.money(node, "limit", path), PackJson.date(node, "sanctionedFrom", path),
                    PackJson.date(node, "sanctionedTo", path), PackJson.optionalMoney(node, "maxAmountSanctioned", path),
                    PackJson.optionalMoney(node, "maxPropertyValue", path), PackJson.optionalMoney(node, "maxStampDutyValue", path),
                    PackJson.bool(node, "requiresNoHouseOwned", path)));
            case "CashPaymentLimit" -> PackJson.construct(path, () -> new CashPaymentLimit(PackJson.money(node, "atMost", path)));
            case "ParticularsThreshold" -> PackJson.construct(path, () -> new ParticularsThreshold(
                    PackJson.money(node, "exceeds", path)));
            case "OwnResidenceHouses" -> PackJson.construct(path, () -> new OwnResidenceHouses(
                    PackJson.integer(node, "houses", path)));
            case "OwnResidenceInterestLimit" -> PackJson.construct(path, () -> new OwnResidenceInterestLimit(
                    PackJson.money(node, "conditionsMet", path), PackJson.money(node, "anyOtherCase", path),
                    PackJson.money(node, "aggregate", path), PackJson.integer(node, "completionYearsAfterBorrowingYear", path),
                    PackJson.optionalDate(node, "borrowedOnOrAfter", path)));
            case "ChargeDeduction" -> PackJson.construct(path, () -> new ChargeDeduction(
                    PackJson.enumValue(node, "limb", path, ChargeDeductionLimb.class)));
            default -> setOffDefinition(tag, node, path);
        };
    }

    /**
     * The orders in which heads, and the parts of the capital-gains head, absorb a loss (D-217, D-243), how a loss is
     * carried forward (D-263), the special-rate parts the unused basic exemption (D-244), and the part a capital-gains
     * bucket falls in (D-289), whether a side's STT was chargeable (D-298) and the parts themselves (D-309).
     */
    private static RuleDefinition setOffDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "AbsorptionOrder" -> {
                List<HeadCode> heads = PackJson.array(node, "heads", path,
                        e -> constant(e.node().asString(), e.path(), HeadCode.class));
                yield PackJson.construct(path, () -> new AbsorptionOrder(heads));
            }
            case "CapitalGainsAbsorptionOrder" -> {
                List<CapitalGainsPart> parts = PackJson.array(node, "parts", path,
                        e -> PackJson.construct(e.path(), () -> new CapitalGainsPart(e.node().asString())));
                yield PackJson.construct(path, () -> new CapitalGainsAbsorptionOrder(parts));
            }
            case "LossCarryForward" -> {
                HeadCode absorbedBy = PackJson.enumValue(node, "absorbedBy", path, HeadCode.class);
                yield PackJson.construct(path, () -> new LossCarryForward(absorbedBy,
                        new TaxYearSpan(PackJson.integer(node, "succeedingYears", path)),
                        PackJson.bool(node, "requiresReturnFiledInTime", path)));
            }
            case "SpecialRateShortfallOrder" -> {
                List<CapitalGainsPart> parts = PackJson.array(node, "parts", path,
                        e -> PackJson.construct(e.path(), () -> new CapitalGainsPart(e.node().asString())));
                yield PackJson.construct(path, () -> new SpecialRateShortfallOrder(parts));
            }
            case "BucketPart" -> PackJson.construct(path, () -> new BucketPart(
                    new CapitalGainsPart(PackJson.text(node, "part", path))));
            case "VehiclePath" -> PackJson.construct(path, () -> new VehiclePath(
                    PackJson.enumValue(node, "computation", path, VehicleComputation.class)));
            case "WearAndTear" -> PackJson.construct(path, () -> new WearAndTear(PackJson.rate(node, "percent", path),
                    PackJson.enumValue(node, "method", path, WearAndTearMethod.class)));
            case "SttChargeability" -> PackJson.construct(path, () -> new SttChargeability(
                    PackJson.text(node, "code", path)));
            case "ShortTermHoldingPeriod" -> PackJson.construct(path, () -> new ShortTermHoldingPeriod(
                    PackJson.integer(node, "months", path)));
            case "SalaryAveragingPeriod" -> PackJson.construct(path, () -> new SalaryAveragingPeriod(
                    PackJson.integer(node, "months", path)));
            case "CapitalGainsParts" -> {
                List<CapitalGainsParts.Declared> parts = PackJson.array(node, "parts", path,
                        e -> PackJson.construct(e.path(), () -> new CapitalGainsParts.Declared(
                                new CapitalGainsPart(PackJson.text(e.node(), "part", e.path())),
                                PackJson.text(e.node(), "term", e.path()),
                                PackJson.bool(e.node(), "canAbsorbLongTermLoss", e.path()))));
                yield PackJson.construct(path, () -> new CapitalGainsParts(parts));
            }
            default -> advanceTaxDefinition(tag, node, path);
        };
    }

    /**
     * The modes a previous-owner row lists only for an asset received before a date (1961 s.49(1)(iii)(b); W-453c): an
     * optional object of mode to date, absent for a row that dates none.
     */
    private static Map<String, LocalDate> datesByName(JsonNode node, String key, String path) {
        Map<String, LocalDate> dates = new LinkedHashMap<>();
        PackJson.optionalObject(node, key, path).ifPresent(names -> names.propertyNames()
                .forEach(name -> dates.put(name, PackJson.date(names, name, path + "." + key))));
        return dates;
    }

    /**
     * A capital-gains provision that names no amount, date or class of its own, so its row carries an empty definition
     * (1961 s.50AA; 2025 s.76; 1961 s.55(3); 2025 s.90(11); 1961 s.49(4); 2025 s.73(1) Table Sl. 17;
     * 1961 s.55(2)(b)(iii); 2025 s.90(9)(c)).
     */
    private static RuleDefinition provisionWithoutParameter(String tag, String path) {
        return switch (tag) {
            case "DeemedShortTerm" -> new DeemedShortTerm();
            case "PreviousOwnerValue" -> new PreviousOwnerValue();
            case "TaxedOnReceipt" -> new TaxedOnReceipt();
            case "LiquidationValue" -> new LiquidationValue();
            default -> throw unreachable(tag, path);
        };
    }

    /**
     * The index a capital gain's cost is lifted by and the year indexation starts from (D-115; 2025 s.72(8)(a)-(b),
     * 1961 s.48 Explanations (iii), (v); W-088g, D-426), and the house-reinvestment exemption's periods and cap
     * (2025 s.86(1), (8); 1961 s.54F(1), its second proviso; W-088i), and a provision not modelled yet with its effect
     * (W-088g4), and an asset deemed short-term whatever its holding (1961 s.50AA; 2025 s.76; W-437a2) — apart only to keep each
     * switch within the complexity limit.
     */
    /** A count of days or months the law fixes: a window, or a deferral and the days to pay after it. */
    private static RuleDefinition periodDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "DayWindow" -> PackJson.construct(path, () -> new DayWindow(PackJson.integer(node, "days", path)));
            case "DeferredTaxPeriod" -> PackJson.construct(path, () -> new DeferredTaxPeriod(
                    PackJson.integer(node, "monthsAfterTaxYearEnd", path), PackJson.integer(node, "daysToPay", path)));
            case "AgeOfMajority" -> PackJson.construct(path, () -> new AgeOfMajority(PackJson.integer(node, "years", path)));
            case "GiverTaxedGifts" -> PackJson.construct(path, () -> new GiverTaxedGifts(
                    Set.copyOf(PackJson.array(node, "relationships", path, e -> e.node().asString())),
                    datesByName(node, "givenFrom", path)));
            case "GrandfatheredCost" -> PackJson.construct(path, () -> new GrandfatheredCost(
                    PackJson.date(node, "valuedOn", path),
                    new CapitalGainsPart(PackJson.text(node, "part", path)),
                    financialYear(PackJson.text(node, "indexedToYear", path), path + ".indexedToYear"),
                    PackJson.date(node, "indexedFromDate", path),
                    Set.copyOf(PackJson.array(node, "indexedAcquisitions", path, e -> e.node().asString())),
                    new GrandfatheredCost.UnlistedShares(
                            Set.copyOf(PackJson.array(node, "previousOwnerModes", path, e -> e.node().asString())),
                            Set.copyOf(PackJson.array(node, "listingExchanges", path, e -> e.node().asString())),
                            PackJson.integer(node, "unlistedMonths", path)),
                    PackJson.enumValue(node, "acrossExchanges", path, GrandfatheredCost.AcrossExchanges.class),
                    PackJson.bool(node, "lastTradedBefore", path)));
            case "ReturnDueDates" -> {
                List<ReturnDueDates.DueDay> days = PackJson.array(node, "days", path,
                        e -> PackJson.construct(e.path(), () -> new ReturnDueDates.DueDay(monthDay(e.node(), e.path()),
                                ConditionJson.conditions(e.node(), "when", e.path()))));
                List<ReturnDueDates.DatedKind> kinds = PackJson.arrayOrEmpty(node, "kinds", path,
                        e -> PackJson.construct(e.path(), () -> new ReturnDueDates.DatedKind(
                                new ReturnKind(PackJson.text(e.node(), "kind", e.path())),
                                PackJson.enumValue(e.node(), "timing", e.path(), ReturnDueDates.Timing.class),
                                PackJson.optionalText(e.node(), "lastDay", e.path()).map(ignored -> monthDay(e.node(), "lastDay", e.path())),
                                PackJson.optionalText(e.node(), "noFormBecause", e.path()))));
                yield PackJson.construct(path, () -> new ReturnDueDates(days, kinds));
            }
            case "RatesByTransferDate" -> ratesByTransferDate(node, path);
            case "RevisedReturnFee" -> PackJson.construct(path, () -> new RevisedReturnFee(monthDay(node, "from", path),
                    PackJson.money(node, "incomeAtMost", path), PackJson.money(node, "lowerFee", path),
                    PackJson.money(node, "fee", path), PackJson.optionalText(node, "reading", path)));
            default -> throw unreachable(tag, path);
        };
    }

    private static RuleDefinition ratesByTransferDate(JsonNode node, String path) {
        List<RatesByTransferDate.Band> bands = PackJson.array(node, "bands", path,
                e -> PackJson.construct(e.path(), () -> new RatesByTransferDate.Band(PackJson.text(e.node(), "name", e.path()),
                        new CapitalGainsPart(PackJson.text(e.node(), "part", e.path())),
                        ConditionJson.conditions(e.node(), "when", e.path()),
                        PackJson.enumValue(e.node(), "basis", e.path(), RatesByTransferDate.Basis.class),
                        PackJson.optionalRate(e.node(), "percent", e.path()),
                        PackJson.optionalText(e.node(), "beforeIndexing", e.path()))));
        return PackJson.construct(path, () -> new RatesByTransferDate(bands,
                new CapitalGainsPart(PackJson.text(node, "exemptPart", path)), PackJson.money(node, "exemptAmount", path)));
    }

    private static RuleDefinition capitalGainsDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "IndexByYear" -> indexByYear(node, path);
            case "IndexedCost" -> PackJson.construct(path, () -> new IndexedCost(
                    financialYear(PackJson.text(node, "floorYear", path), path + ".floorYear")));
            case "ExemptReinvestment" -> PackJson.construct(path, () -> new ExemptReinvestment(
                    PackJson.integer(node, "monthsBeforePurchase", path),
                    PackJson.integer(node, "monthsAfterPurchase", path),
                    PackJson.integer(node, "monthsBeforeConstruction", path),
                    PackJson.integer(node, "monthsAfterConstruction", path),
                    PackJson.money(node, "newAssetCostCap", path),
                    Set.copyOf(PackJson.array(node, "depositBy", path,
                            e -> ExemptReinvestment.DepositDeadline.valueOf(e.node().asString())))));
            case "ChargeBackPeriods" -> {
                List<ChargeBackPeriods.Period> periods = PackJson.array(node, "periods", path,
                        e -> PackJson.construct(e.path(), () -> new ChargeBackPeriods.Period(
                                PackJson.text(e.node(), "event", e.path()),
                                PackJson.enumValue(e.node(), "from", e.path(), ChargeBackPeriods.Anchor.class),
                                PackJson.integer(e.node(), "months", e.path()))));
                yield PackJson.construct(path, () -> new ChargeBackPeriods(periods));
            }
            case "NotModelledProvision" -> PackJson.construct(path, () -> new NotModelledProvision(
                    PackJson.text(node, "subject", path),
                    PackJson.enumValue(node, "effect", path, NotModelledProvision.TaxEffect.class)));
            case "LegalReview" -> PackJson.construct(path, () -> new LegalReview(PackJson.text(node, "message", path)));
            case "DeemedShortTerm", "PreviousOwnerValue", "TaxedOnReceipt", "LiquidationValue" ->
                    provisionWithoutParameter(tag, path);
            case "DeemedConsideration" -> PackJson.construct(path, () -> new DeemedConsideration(
                    PackJson.rate(node, "tolerancePercent", path),
                    Set.copyOf(PackJson.array(node, "agreementPaymentModes", path, e -> e.node().asString()))));
            case "CostOfImprovement" -> PackJson.construct(path, () -> new CostOfImprovement(
                    PackJson.date(node, "floorDate", path)));
            case "FairMarketValueOption" -> PackJson.construct(path, () -> new FairMarketValueOption(
                    PackJson.date(node, "baseDate", path), PackJson.bool(node, "capByStampDutyValue", path)));
            case "PreviousOwnerModes" -> PackJson.construct(path, () -> new PreviousOwnerModes(
                    Set.copyOf(PackJson.array(node, "modes", path, e -> e.node().asString())),
                    datesByName(node, "receivedBefore", path)));
            default -> throw unreachable(tag, path);
        };
    }

    /**
     * Advance tax, the interest on it and on a late return, and the late-return fee (2025 ss.403 – 408, 423 – 425, 428; 1961
     * ss.207 – 211, 234A – 234C, 234F; Rules 2026 r.269; W-089c, W-112), and the earlier years a lump-sum receipt is
     * averaged over (Rules 2026 r.73(1) Table Sl. 2 – 5; W-089a1), and the particulars that may lower a salary deduction (2025
     * s.392(4)(b); W-454b2) — apart only to keep each switch within the complexity limit.
     */
    private static RuleDefinition advanceTaxDefinition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "EarlierYearsAverage" -> PackJson.construct(path, () -> new EarlierYearsAverage(
                    PackJson.integer(node, "years", path), PackJson.integer(node, "shareOneOver", path)));
            case "AdvanceTaxLiability" -> PackJson.construct(path, () -> new AdvanceTaxLiability(
                    PackJson.integer(node, "exemptFromAge", path), PackJson.money(node, "atLeast", path)));
            case "InstalmentSchedule" -> {
                List<InstalmentSchedule.Instalment> instalments = PackJson.array(node, "instalments", path,
                        e -> PackJson.construct(e.path(), () -> new InstalmentSchedule.Instalment(
                                monthDay(e.node(), e.path()), PackJson.rate(e.node(), "cumulativePercent", e.path()))));
                yield PackJson.construct(path, () -> new InstalmentSchedule(instalments));
            }
            case "DefermentInterest" -> {
                List<DefermentInterest.Step> steps = PackJson.array(node, "steps", path,
                        e -> PackJson.construct(e.path(), () -> new DefermentInterest.Step(monthDay(e.node(), e.path()),
                                PackJson.rate(e.node(), "sharePercent", e.path()),
                                PackJson.rate(e.node(), "interestPercent", e.path()),
                                PackJson.optionalRate(e.node(), "noInterestFromPercent", e.path()))));
                List<DefermentInterest.RelievedIncome> relieved = PackJson.array(node, "relievedIncomes", path,
                        e -> PackJson.enumValue(e.node(), "income", e.path(), DefermentInterest.RelievedIncome.class));
                MonthDay paidBy = monthDay(node, "relievedIfPaidBy", path);
                yield PackJson.construct(path, () -> new DefermentInterest(steps, relieved, paidBy));
            }
            case "MonthlyInterest" -> PackJson.construct(path, () -> new MonthlyInterest(
                    PackJson.rate(node, "perMonthPercent", path), PackJson.bool(node, "statesPartOfMonth", path)));
            case "AdvanceShortfallInterest" -> PackJson.construct(path, () -> new AdvanceShortfallInterest(
                    PackJson.rate(node, "paidBelowPercent", path), PackJson.rate(node, "perMonthPercent", path)));
            case "InterestCalculation" -> PackJson.construct(path, () -> new InterestCalculation(
                    PackJson.money(node, "baseRoundedDownTo", path), PackJson.bool(node, "fractionOfMonthCountsWhole", path)));
            case "RefundInterest" -> PackJson.construct(path, () -> new RefundInterest(
                    PackJson.rate(node, "perMonthPercent", path), PackJson.rate(node, "noInterestBelowSharePercent", path)));
            case "LateReturnFee" -> PackJson.construct(path, () -> new LateReturnFee(PackJson.money(node, "incomeAtMost", path),
                    PackJson.money(node, "lowerFee", path), PackJson.bool(node, "lowerFeeIsCeiling", path),
                    PackJson.money(node, "fee", path)));
            case "LoweringParticulars" -> {
                List<FurnishedParticular> kinds = PackJson.array(node, "kinds", path,
                        e -> constant(e.node().asString(), e.path(), FurnishedParticular.class));
                yield PackJson.construct(path, () -> new LoweringParticulars(Set.copyOf(kinds)));
            }
            case "EvidencedClaims" -> {
                List<EvidencedClaim> claims = PackJson.array(node, "claims", path,
                        e -> constant(e.node().asString(), e.path(), EvidencedClaim.class));
                yield PackJson.construct(path, () -> new EvidencedClaims(Set.copyOf(claims)));
            }
            default -> throw unreachable(tag, path);
        };
    }

    /** A day of the year written {@code "06-15"}, as the Tables write "15th June". */
    private static MonthDay monthDay(JsonNode node, String path) {
        return monthDay(node, "dueOn", path);
    }

    private static MonthDay monthDay(JsonNode node, String field, String path) {
        return PackJson.monthDay(node, field, path);
    }

    /** Each entry names its financial year as a label, {@code "2023-24"}, so the table reads as the notification. */
    private static IndexByYear indexByYear(JsonNode node, String path) {
        List<Map.Entry<TaxYearId, Integer>> entries = PackJson.array(node, "years", path,
                e -> Map.entry(financialYear(PackJson.text(e.node(), "financialYear", e.path()),
                                e.path() + ".financialYear"),
                        PackJson.integer(e.node(), "index", e.path())));
        Map<TaxYearId, Integer> table = new LinkedHashMap<>();
        for (Map.Entry<TaxYearId, Integer> entry : entries) {
            if (table.put(entry.getKey(), entry.getValue()) != null) {
                throw new PackValidationException(path + ".years lists " + entry.getKey().label() + " twice");
            }
        }
        return PackJson.construct(path, () -> new IndexByYear(table));
    }

    private static TaxYearId financialYear(String label, String where) {
        TaxYearId year;
        try {
            year = TaxYearId.of(Integer.parseInt(label.substring(0, Math.min(4, label.length()))));
        } catch (NumberFormatException e) {
            throw new PackValidationException(where + " must read like \"2023-24\", but was \"" + label + "\"");
        }
        if (!year.label().equals(label)) {
            throw new PackValidationException(where + " must read like \"2023-24\", but was \"" + label + "\"");
        }
        return year;
    }

    private static DisabledTransportLimit disabledTransportLimit(JsonNode node, String path) {
        List<TransportDisability> conditions = PackJson.array(node, "conditions", path,
                e -> constant(e.node().asString(), e.path(), TransportDisability.class));
        Money perMonth = PackJson.money(node, "perMonth", path);
        Optional<Money> perMonthInOtherCities = PackJson.optionalMoney(node, "perMonthInOtherCities", path);
        boolean plusDearnessAllowance = PackJson.bool(node, "plusDearnessAllowanceThereon", path);
        return PackJson.construct(path, () -> new DisabledTransportLimit(
                Set.copyOf(conditions), perMonth, perMonthInOtherCities, plusDearnessAllowance));
    }

    /** An enum constant, named in the failure with the constants there are. */
    private static <E extends Enum<E>> E constant(String raw, String path, Class<E> type) {
        for (E candidate : type.getEnumConstants()) {
            if (candidate.name().equals(raw)) {
                return candidate;
            }
        }
        throw new PackValidationException(path + " must be one of "
                + Arrays.toString(type.getEnumConstants()) + ", but was \"" + raw + "\"");
    }

    private static PackValidationException unreachable(String tag, String path) {
        return new PackValidationException(path + " has unhandled type \"" + tag + "\"");
    }
}
