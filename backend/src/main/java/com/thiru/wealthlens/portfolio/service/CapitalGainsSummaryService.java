package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.dto.Acquisition;
import com.thiru.wealthlens.portfolio.dto.BondFacts;
import com.thiru.wealthlens.portfolio.dto.CapitalGainsAmounts;
import com.thiru.wealthlens.portfolio.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.dto.FundShares;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.dto.SideCharges;
import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.dto.TradeVenue;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.dto.enums.SttEvidence;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes a user's realised capital gains for a financial year as {@link CapitalGainsSummary} — the one read-model
 * the tax side consumes, called synchronously ({@code 07-architecture.md} X1.3, X1.4; D-238).
 *
 * <p>Built from {@code trade_outcomes}, the only record that keeps the asset beside each disposal; a mutual fund's sale carries
 * the fund's holdings shares for the sale's tax year, which the owner registers, and is refused without them (W-437a, D-1073).
 * A bucket publishes what its rows fetched, what they cost and every charge on each side — the breakdown by code and
 * the user-entered misc charge — never a gain: which charges reduce a gain is the law of the year, the tax side's rule
 * data (2025 s.72; 1961 s.48; W-162a, D-375). Each row's sale value and cost are taken to the paisa before they are
 * summed, as a contract note shows them. A row that bore broker charges but kept no breakdown of them cannot be
 * quantified at all, and refuses the year rather than publish a charge of unknown kind. A row with no breakdown on a
 * side says nothing of securities transaction tax there, so that side's STT is {@code UNKNOWN}, never
 * {@code NOT_PAID} (D-292).
 *
 * <p>Rows are chosen by sell date, not by their stored year, which is written in two forms (W-086a).
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CapitalGainsSummaryService {

    /** The charge catalogue's code for securities transaction tax. */
    public static final String STT = "STT";

    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final InstrumentFundSharesService instrumentFundSharesService;
    private final InstrumentBondFactsService instrumentBondFactsService;
    private final InstrumentBusinessTrustService instrumentBusinessTrustService;
    private final Clock clock;
    private final InstrumentValuationService instrumentValuationService;

    /**
     * The summary of {@code email}'s disposals sold in {@code financialYear} that {@code holder} takes (W-485).
     *
     * @param financialYear the year as {@link FinancialYear#label()} writes it, such as {@code 2025-2026}
     * @throws IllegalArgumentException if the year is malformed, or a disposal's charges are not broken down
     */
    public CapitalGainsSummary summaryFor(String email, String financialYear, TradeHolder holder) {
        FinancialYear year = FinancialYear.parse(financialYear);
        // The finder excludes both ends, so the day before the year opens and the day after it closes bound it.
        List<TradeOutcomeEntity> rows = tradeOutcomeRepository.findByEmailAndSellDateBetween(email,
                year.startsOn().minusDays(1), year.endsOn().plusDays(1)).stream()
                .filter(row -> holder.includes(row.getAccountHolderId()))
                .toList();
        requireQuantifiable(rows);
        Map<String, List<InstrumentValuation>> observations = instrumentValuationService.forStocks(rows.stream()
                .filter(SaleValuationBasis::carriesValuations).map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<BucketKey, List<TradeOutcomeEntity>> groups = rows.stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate,
                        Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(TradeOutcomeEntity::getId))
                .collect(Collectors.groupingBy(row -> keyOf(row, observations), LinkedHashMap::new, Collectors.toList()));
        List<CapitalGainsBucket> buckets = new ArrayList<>();
        Map<Integer, SaleValuations> valuations = new TreeMap<>();
        groups.forEach((key, group) -> {
            if (SaleValuationBasis.carriesValuations(group.getFirst())) {
                valuations.put(buckets.size(), SaleValuationBasis.of(group, observations));
            }
            CapitalGainsAmounts amounts = group.stream().map(CapitalGainsSummaryService::amountsOf)
                    .reduce(CapitalGainsAmounts::plus).orElseThrow();
            buckets.add(key.bucket(amounts));
        });
        log.debug("Capital-gains summary for {} {}: {} disposals in {} buckets", email, financialYear, rows.size(),
                buckets.size());
        return new CapitalGainsSummary(email, financialYear, buckets, clock.instant(), referenceOf(rows, valuations), valuations);
    }

    private BucketKey keyOf(TradeOutcomeEntity row, Map<String, List<InstrumentValuation>> observations) {
        boolean individual = row.getAssetType() == AssetType.LAND_OR_BUILDING
                || !SaleValuationBasis.observationsFor(row, observations).isEmpty();
        return BucketKey.of(row, fundSharesOf(row), bondFactsOf(row), businessTrustKindOf(row),
                individual ? Optional.of(row.getId()) : Optional.empty());
    }

    /**
     * A mutual fund's holdings shares for the tax year the unit was sold in, which its term and rate turn on (W-437a); refused
     * when the owner has not registered them, never defaulted. Empty for any other asset.
     */
    private Optional<FundShares> fundSharesOf(TradeOutcomeEntity row) {
        if (row.getAssetType() != AssetType.MUTUAL_FUND) {
            return Optional.empty();
        }
        FinancialYear year = FinancialYear.containing(BucketKey.transferredOnOf(row));
        return Optional.of(instrumentFundSharesService.sharesFor(row.getStockCode(), year).orElseThrow(() ->
                new IllegalArgumentException("The fund " + row.getStockCode() + " was sold in " + year.label() + " but its"
                        + " holdings shares for that year are not registered, so whether its units are equity-oriented or a"
                        + " Specified Mutual Fund's is unknown; register them at POST /api/v1/admin/portfolio/instrument-fund-shares")));
    }

    /**
     * A bond or debenture's registered facts, which its term turns on (W-437c, D-1088); refused when the owner has not registered
     * them, never defaulted. Empty for any other asset.
     */
    private Optional<BondFacts> bondFactsOf(TradeOutcomeEntity row) {
        if (row.getAssetType() != AssetType.BOND) {
            return Optional.empty();
        }
        return Optional.of(instrumentBondFactsService.factsFor(row.getStockCode()).orElseThrow(() ->
                new IllegalArgumentException("The bond " + row.getStockCode() + " was sold but its facts are not registered, so"
                        + " whether it is listed or a market-linked debenture is unknown; register them at"
                        + " POST /api/v1/admin/portfolio/instrument-bond-facts")));
    }

    /** A registered business-trust unit's kind (REIT or InvIT; W-600, D-1501); empty for an unregistered instrument. */
    private Optional<BusinessTrustKind> businessTrustKindOf(TradeOutcomeEntity row) {
        if (row.getAssetType() != AssetType.EQUITY || row.getStockCode() == null) {
            return Optional.empty();
        }
        return instrumentBusinessTrustService.kindFor(row.getStockCode());
    }

    /** Every row's cost and charges are quantifiable before the year computes (W-586c C6; bounded dates are decided by the engine, W-597). */
    private static void requireQuantifiable(List<TradeOutcomeEntity> rows) {
        List<TradeOutcomeEntity> ordered = rows.stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(TradeOutcomeEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        ordered.stream()
                .filter(row -> row.getCostEvidence() == CostEvidence.UNKNOWN_COST)
                .findFirst()
                .ifPresent(first -> {
                    throw new IllegalArgumentException("The sale of " + SaleShortfall.wholeOrDecimal(first.getSellQuantity()) + " "
                            + first.getStockCode() + " on " + first.getSellDate()
                            + " rests on an opening of unknown cost; state its cost to compute this year");
                });
        List<TradeOutcomeEntity> unknown = rows.stream()
                .filter(row -> withoutBreakup(row.getBuyBrokerCharges(), row.getBuyChargeBreakup())
                        || withoutBreakup(row.getSellBrokerCharges(), row.getSellChargeBreakup()))
                .toList();
        if (!unknown.isEmpty()) {
            TradeOutcomeEntity first = unknown.getFirst();
            throw new IllegalArgumentException(unknown.size() + " disposal(s) bore broker charges but kept no breakdown"
                    + " of them, so which of them reduce a capital gain is unknown — the first sold "
                    + first.getStockCode() + " on " + first.getSellDate() + "; a trade a rate card prices can be recorded again,"
                    + " and one no card prices cannot be computed until its charges can be entered by code");
        }
    }

    private static boolean withoutBreakup(double charges, Map<String, Double> breakup) {
        return charges != 0 && (breakup == null || breakup.isEmpty());
    }

    /** The row's sale value and adjusted cost, each to the paisa, and its charges on each side as recorded. */
    private static CapitalGainsAmounts amountsOf(TradeOutcomeEntity row) {
        if (row.getSellQuantity() == null || row.getBuyQuantity() == null) {
            throw new IllegalArgumentException("The disposal " + row.getId() + " has no quantity, so what it fetched"
                    + " and cost cannot be computed");
        }
        return new CapitalGainsAmounts(row.getSellPrice() * row.getSellQuantity(),
                row.getCorporateActionAdjustedBuyPrice() * row.getBuyQuantity(),
                sideOf(row.getBuyChargeBreakup(), row.getBuyMiscCharges()),
                sideOf(row.getSellChargeBreakup(), row.getSellMiscCharges()));
    }

    private static SideCharges sideOf(Map<String, Double> breakup, double miscRupees) {
        return new SideCharges(breakup == null ? Map.of() : breakup, miscRupees);
    }

    /**
     * Rows share a bucket when all its facts agree. Land sales and security disposals with a registered valuation use their
     * own row id because their value and proceeds must be compared per disposal (W-088g6, W-586d).
     */
    private record BucketKey(AssetType assetType, Optional<String> saleId, Optional<FundShares> fundShares,
            Optional<BondFacts> bondFacts, Optional<BusinessTrustKind> businessTrustKind, Optional<PropertyKind> propertyKind,
            Optional<Double> stampDutyValueRupees,
            Optional<PropertyAgreement> agreement, List<PropertyImprovement> improvements, Optional<PropertyValuation> valuation,
            Optional<PropertyPreviousOwner> previousOwner, Optional<Double> taxedOnReceiptRupees, SttEvidence sttOnAcquisition, SttEvidence sttOnTransfer,
            TradeVenue acquisitionVenue, TradeVenue transferVenue, Acquisition acquisition, LocalDate acquiredOn,
            AcquisitionDateBound acquiredOnBound, PreviousOwnerAcquisition previousOwnerAcquisition,
            LocalDate transferredOn, Optional<LocalDate> maturesOn, Optional<CorporateActionType> disposalCorporateAction) {

        static BucketKey of(TradeOutcomeEntity row, Optional<FundShares> fundShares, Optional<BondFacts> bondFacts,
                            Optional<BusinessTrustKind> businessTrustKind, Optional<String> saleId) {
            AcquisitionDateBound bound = row.getAcquisitionDateBound() == null
                    ? AcquisitionDateBound.EXACT : row.getAcquisitionDateBound();
            PreviousOwnerAcquisition previousOwnerAcquisition = row.getPreviousOwnerAcquisition() == null
                    ? PreviousOwnerAcquisition.UNSTATED : row.getPreviousOwnerAcquisition();
            return new BucketKey(row.getAssetType(), saleId,
                    fundShares, bondFacts, businessTrustKind, Optional.ofNullable(row.getPropertyKind()),
                    Optional.ofNullable(row.getStampDutyValue()),
                    Optional.ofNullable(row.getAgreement()),
                    row.getImprovements() == null ? List.of() : List.copyOf(row.getImprovements()),
                    PropertyValuation.storedOn(row),
                    Optional.ofNullable(row.getPreviousOwner()),
                    Optional.ofNullable(row.getTaxedOnReceipt()),
                    sttEvidenceOf(row.getBuyChargeBreakup()),
                    sttEvidenceOf(row.getSellChargeBreakup()),
                    TradeVenue.stored(row.getBuyExchangeName(), row.getBuySegment()),
                    TradeVenue.stored(row.getSellExchangeName(), row.getSellSegment()),
                    Acquisition.stored(row.getAcquisitionMode(), row.getAcquisitionCorporateAction()),
                    acquiredOnOf(row), bound, previousOwnerAcquisition, transferredOnOf(row), Optional.ofNullable(row.getMaturityDate()),
                    Optional.ofNullable(row.getDisposalCorporateAction()));
        }

        CapitalGainsBucket bucket(CapitalGainsAmounts amounts) {
            return new CapitalGainsBucket(assetType, fundShares, bondFacts, businessTrustKind, propertyKind, sttOnAcquisition,
                    sttOnTransfer, acquisitionVenue, transferVenue, acquisition, acquiredOn, transferredOn,
                    maturesOn, stampDutyValueRupees, agreement, improvements, valuation, previousOwner, taxedOnReceiptRupees,
                    saleId, amounts, disposalCorporateAction, acquiredOnBound, previousOwnerAcquisition);
        }

        private static LocalDate acquiredOnOf(TradeOutcomeEntity row) {
            if (row.getBuyDate() == null) {
                throw new IllegalArgumentException("The disposal " + row.getId() + " has no buy date, so when it was"
                        + " acquired is unknown");
            }
            return row.getBuyDate();
        }

        static LocalDate transferredOnOf(TradeOutcomeEntity row) {
            if (row.getSellDate() == null) {
                throw new IllegalArgumentException("The disposal " + row.getId() + " has no sell date, so when it was"
                        + " transferred is unknown");
            }
            return row.getSellDate();
        }
    }

    /**
     * What a side's breakdown says of securities transaction tax — the condition S2 ss.196 and 198 turn on (D-241). The
     * charge engine writes a line for each charge it levied, so a breakdown without one records none; no breakdown
     * records nothing (D-292).
     */
    private static SttEvidence sttEvidenceOf(Map<String, Double> breakup) {
        if (breakup == null || breakup.isEmpty()) {
            return SttEvidence.UNKNOWN;
        }
        return breakup.getOrDefault(STT, 0.0) > 0 ? SttEvidence.PAID : SttEvidence.NOT_PAID;
    }

    /** {@code trade_outcomes:} and a digest of the rows read, so a later read of changed rows names another run. */
    private static String referenceOf(List<TradeOutcomeEntity> rows, Map<Integer, SaleValuations> valuations) {
        String material = rows.stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getId))
                .map(row -> row.getId() + ":" + materialOf(amountsOf(row)) + stampDutyMaterialOf(row) + improvementMaterialOf(row)
                        + valuationMaterialOf(row) + agreementMaterialOf(row) + previousOwnerMaterialOf(row)
                        + taxedOnReceiptMaterialOf(row)
                        + (row.getDisposalCorporateAction() == null ? "" : "/disposal" + row.getDisposalCorporateAction())
                        + (row.getAcquisitionDateBound() == AcquisitionDateBound.ON_OR_BEFORE ? "/boundON_OR_BEFORE" : "")
                        + (row.getPreviousOwnerAcquisition() == null
                                || row.getPreviousOwnerAcquisition() == PreviousOwnerAcquisition.UNSTATED ? ""
                                : "/previousOwnerAcquisition" + row.getPreviousOwnerAcquisition()))
                .collect(Collectors.joining("\n"));
        String valued = valuations.entrySet().stream()
                .filter(entry -> !entry.getValue().valuesRupees().isEmpty()
                        || !entry.getValue().unavailable().isEmpty()
                        || !entry.getValue().notListedOn().isEmpty())
                .map(entry -> entry.getKey() + ":" + entry.getValue().stockCodes()
                        + new TreeMap<>(entry.getValue().valuesRupees()) + new TreeMap<>(entry.getValue().unavailable())
                        + (entry.getValue().notListedOn().isEmpty() ? "" : entry.getValue().notListedOn()))
                .collect(Collectors.joining("\n", "\n", ""));
        return "trade_outcomes:" + TradeFingerprint.sha256(valued.isBlank() ? material : material + valued);
    }

    /** A land sale's stamp duty value, so a sale entered again with another value names another run; nothing otherwise. */
    private static String stampDutyMaterialOf(TradeOutcomeEntity row) {
        return row.getStampDutyValue() == null ? "" : "/sdv" + row.getStampDutyValue();
    }

    /** A land sale's improvements, so a sale entered again with others names another run; nothing where there are none. */
    private static String improvementMaterialOf(TradeOutcomeEntity row) {
        return row.getImprovements() == null || row.getImprovements().isEmpty() ? ""
                : "/improvements" + row.getImprovements();
    }

    /** A land sale's valuation, so a sale entered again with another names another run; nothing where there is none. */
    private static String valuationMaterialOf(TradeOutcomeEntity row) {
        return PropertyValuation.storedOn(row).map(valuation -> "/valuation" + valuation).orElse("");
    }

    /** A land sale's agreement, so a sale entered again with another names another run; nothing where there is none. */
    private static String agreementMaterialOf(TradeOutcomeEntity row) {
        return row.getAgreement() == null ? "" : "/agreement" + row.getAgreement();
    }

    /** A land sale's previous owner, so a sale entered again with another names another run; nothing for a purchase. */
    private static String previousOwnerMaterialOf(TradeOutcomeEntity row) {
        return row.getPreviousOwner() == null ? "" : "/previous" + row.getAcquisitionMode() + row.getPreviousOwner();
    }

    /** A land sale's amount taxed on receipt, so a sale entered again with another names another run; nothing otherwise. */
    private static String taxedOnReceiptMaterialOf(TradeOutcomeEntity row) {
        return row.getTaxedOnReceipt() == null ? "" : "/taxed" + row.getTaxedOnReceipt();
    }

    /** A row's amounts in a fixed order, its codes sorted, so the digest does not turn on a map's iteration order. */
    private static String materialOf(CapitalGainsAmounts amounts) {
        return amounts.considerationRupees() + "/" + amounts.costRupees() + "/"
                + new TreeMap<>(amounts.acquisition().rupeesByCode()) + "+" + amounts.acquisition().miscRupees() + "/"
                + new TreeMap<>(amounts.transfer().rupeesByCode()) + "+" + amounts.transfer().miscRupees();
    }
}
