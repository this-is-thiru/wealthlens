package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.Acquisition;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsAmounts;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsGift;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSales;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.dto.GiftedSale;
import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.portfolio.profitloss.dto.enums.SttEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TradeVenue;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.SaleShortfall;
import com.thiru.wealthlens.portfolio.trade.service.SaleValuationBasis;
import com.thiru.wealthlens.portfolio.trade.service.TradeFingerprint;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.modulith.NamedInterface;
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
 * summed, as a contract note shows them. A sale that bore broker charges but kept no breakdown of them joins
 * no bucket and is listed by name instead, since which of them reduce its gain is unknown (W-643); so is one that rests on an
 * opening of unknown cost (W-741). A row with no breakdown on a
 * side says nothing of securities transaction tax there, so that side's STT is {@code UNKNOWN}, never
 * {@code NOT_PAID} (D-292).
 *
 * <p>Rows are chosen by sell date, not by their stored year, which is written in two forms (W-086a).
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
@NamedInterface(name = "gains", propagate = false)
public class CapitalGainsSummaryService {

    /** The charge catalogue's code for securities transaction tax. */
    public static final String STT = "STT";

    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final InstrumentFundSharesService instrumentFundSharesService;
    private final InstrumentService instrumentService;
    private final Clock clock;
    private final InstrumentValuationService instrumentValuationService;
    private final SecurityMovementRepository securityMovementRepository;
    private final TransactionRepository transactionRepository;

    /**
     * The summary of {@code email}'s disposals sold in {@code financialYear} that {@code holder} takes (W-485).
     *
     * @param financialYear the year as {@link FinancialYear#label()} writes it, such as {@code 2025-2026}
     * @throws IllegalArgumentException if the year is malformed
     */
    public CapitalGainsSummary summaryFor(String email, String financialYear, TradeHolder holder) {
        return read(email, financialYear, rowsSoldBy(email, FinancialYear.parse(financialYear), holder), holder, false).summary();
    }

    /**
     * {@link #summaryFor} with each sale and purchase in a bucket of its own, named: sales alike in every fact the law asks about may be of
     * different stocks, so a grouped bucket has no one name (W-762).
     */
    public CapitalGainsSales salesFor(String email, String financialYear, TradeHolder holder) {
        return read(email, financialYear, rowsSoldBy(email, FinancialYear.parse(financialYear), holder), holder, true);
    }

    /**
     * {@link #summaryFor(String, String, TradeHolder)} of the sales that are the holder's income: what they sold less the gifts another
     * is taxed on, and what others sold of the gifts they are taxed on themselves (W-968).
     *
     * @param giversIncome whether a gift to such a relation on such a day leaves its income the giver's
     */
    public CapitalGainsSummary summaryFor(String email, String financialYear, TradeHolder holder,
            BiPredicate<GiftRelationship, LocalDate> giversIncome) {
        return read(email, financialYear, rowsTaxedOn(email, FinancialYear.parse(financialYear), holder, giversIncome), holder, false).summary();
    }

    /** {@link #salesFor(String, String, TradeHolder)} of the sales that are the holder's income, chosen as the summary's are. */
    public CapitalGainsSales salesFor(String email, String financialYear, TradeHolder holder,
            BiPredicate<GiftRelationship, LocalDate> giversIncome) {
        return read(email, financialYear, rowsTaxedOn(email, FinancialYear.parse(financialYear), holder, giversIncome), holder, true);
    }

    /** The year's sales of what {@code holder} was given by, or gave to, another account holder, by day (W-968). */
    public List<GiftedSale> giftedSalesFor(String email, String financialYear, TradeHolder holder) {
        Map<String, TradeOutcomeRepository.GiftedEntry> gifted = tradeOutcomeRepository.giftedEntries(email, holder.accountHolderId()).stream()
                .collect(Collectors.toMap(TradeOutcomeRepository.GiftedEntry::getEntryId, Function.identity()));
        return salesOf(email, FinancialYear.parse(financialYear), gifted.keySet()).stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate).thenComparing(TradeOutcomeEntity::getId)).map(row -> {
                    TradeOutcomeRepository.GiftedEntry gift = gifted.get(row.getSourceBuyEntryId());
                    return new GiftedSale(gift.getGiftId(), gift.getGiver(), gift.getReceiver(), relationshipOf(gift), gift.getGivenOn(),
                            row.getSourceSellTransactionId(), row.getStockCode(), row.getStockName(), row.getSellQuantity(), row.getSellDate());
                }).toList();
    }

    /** The holders who gave {@code holder} shares, or were given theirs, where the owner has said what the two were to each other (W-968). */
    public Set<String> holdersInGiftsWith(String email, TradeHolder holder) {
        return tradeOutcomeRepository.giftedEntries(email, holder.accountHolderId()).stream().filter(gift -> relationshipOf(gift).isPresent())
                .map(gift -> gift.getGiver().equals(holder.accountHolderId()) ? gift.getReceiver() : gift.getGiver())
                .collect(Collectors.toSet());
    }

    private static Optional<GiftRelationship> relationshipOf(TradeOutcomeRepository.GiftedEntry gift) {
        return Optional.ofNullable(gift.getRelationship()).map(GiftRelationship::valueOf);
    }

    private List<TradeOutcomeEntity> salesOf(String email, FinancialYear year, Set<String> entries) {
        return entries.isEmpty() ? List.of()
                : tradeOutcomeRepository.findByEmailAndSourceBuyEntryIdInAndSellDateBetween(email, entries, year.startsOn(), year.endsOn());
    }

    private List<TradeOutcomeEntity> rowsSoldBy(String email, FinancialYear year, TradeHolder holder) {
        return tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(email, holder.accountHolderId(), year.startsOn(),
                year.endsOn());
    }

    private List<TradeOutcomeEntity> rowsTaxedOn(String email, FinancialYear year, TradeHolder holder,
            BiPredicate<GiftRelationship, LocalDate> giversIncome) {
        Map<Boolean, Set<String>> entriesByGiver = tradeOutcomeRepository.giftedEntries(email, holder.accountHolderId()).stream()
                .filter(gift -> relationshipOf(gift).filter(relation -> giversIncome.test(relation, gift.getGivenOn())).isPresent())
                .collect(Collectors.partitioningBy(gift -> gift.getGiver().equals(holder.accountHolderId()),
                        Collectors.mapping(TradeOutcomeRepository.GiftedEntry::getEntryId, Collectors.toSet())));
        return Stream.concat(rowsSoldBy(email, year, holder).stream()
                        .filter(row -> row.getSourceBuyEntryId() == null || !entriesByGiver.get(false).contains(row.getSourceBuyEntryId())),
                salesOf(email, year, entriesByGiver.get(true)).stream()).toList();
    }

    /** What was declared of the shares these rows sold, whoever sold them. */
    private Map<String, TradeOutcomeRepository.RecordedEvidence> evidenceOf(String email, List<TradeOutcomeEntity> rows) {
        return rows.stream().filter(row -> row.getAssetType() == AssetType.EQUITY).map(TradeOutcomeEntity::getAccountHolderId).distinct()
                .flatMap(seller -> tradeOutcomeRepository.shareEvidence(email, seller).stream())
                .collect(Collectors.toMap(TradeOutcomeRepository.RecordedEvidence::getEntryId, Function.identity()));
    }

    private CapitalGainsSales read(String email, String financialYear, List<TradeOutcomeEntity> rows, TradeHolder holder,
            boolean eachSaleApart) {
        FinancialYear year = FinancialYear.parse(financialYear);
        Map<String, TradeOutcomeRepository.RecordedEvidence> recorded = evidenceOf(email, rows);
        InstrumentFacts facts = factsOf(rows, year, recorded);
        List<SaleWithoutFacts> withoutFacts = Stream.of(withoutKnownCost(rows).stream(),
                        rows.stream().flatMap(row -> withoutFacts(row, facts, year).stream()), withoutChargesByCode(rows).stream())
                .flatMap(Function.identity())
                .sorted(Comparator.comparing(SaleWithoutFacts::soldOn)
                        .thenComparing(SaleWithoutFacts::stockCode, Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
        Map<String, List<InstrumentValuation>> observations = instrumentValuationService.forStocks(rows.stream()
                .filter(SaleValuationBasis::carriesValuations).map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<String, ShareEvidence> evidence = recorded.values().stream().collect(Collectors.toMap(
                TradeOutcomeRepository.RecordedEvidence::getEntryId, row -> TJsonMapper.safeRead(row.getBody(), ShareEvidence.class)));
        Map<BucketKey, List<TradeOutcomeEntity>> groups = rows.stream()
                .filter(row -> !hasUnknownCost(row) && !withoutBreakup(row) && withoutFacts(row, facts, year).isEmpty())
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate,
                        Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(TradeOutcomeEntity::getId))
                .collect(Collectors.groupingBy(row -> keyOf(row, facts, observations,
                        eachSaleApart || SaleValuationBasis.hasEvidence(row, evidence)), LinkedHashMap::new, Collectors.toList()));
        List<CapitalGainsBucket> buckets = new ArrayList<>();
        Map<Integer, SaleValuations> valuations = new TreeMap<>();
        groups.forEach((key, group) -> {
            if (SaleValuationBasis.carriesValuations(group.getFirst())) {
                valuations.put(buckets.size(), SaleValuationBasis.of(group, observations, evidence));
            }
            CapitalGainsAmounts amounts = group.stream().map(CapitalGainsSummaryService::amountsOf)
                    .reduce(CapitalGainsAmounts::plus).orElseThrow();
            buckets.add(key.bucket(amounts));
        });
        List<CapitalGainsGift> giftsMade = giftsMadeOf(email, year, holder);
        log.debug("Capital-gains summary for {} {}: {} disposals in {} buckets, {} without facts, {} gifts made", email, financialYear,
                rows.size(), buckets.size(), withoutFacts.size(), giftsMade.size());
        CapitalGainsSummary summary = new CapitalGainsSummary(email, financialYear, buckets, clock.instant(),
                referenceOf(rows, valuations, giftsMade), valuations, giftsMade, withoutFacts);
        return new CapitalGainsSales(summary, groups.values().stream().map(List::getFirst)
                .map(row -> new SoldStock(row.getStockCode(), row.getStockName(), row.getSellQuantity(),
                        row.getSourceSellTransactionId(), row.getSourceBuyLotId())).toList());
    }

    private List<CapitalGainsGift> giftsMadeOf(String email, FinancialYear year, TradeHolder holder) {
        List<SecurityMovementEntity> debits = securityMovementRepository.findGiftsMade(email, holder.accountHolderId(), year.startsOn(),
                year.endsOn());
        if (debits.isEmpty()) {
            return List.of();
        }
        Map<String, List<SecurityMovementEntity>> creditsByDebit = securityMovementRepository
                .findByEmailAndCounterpartyMovementIdInAndDirectionAndVoidedFalse(
                email, debits.stream().map(SecurityMovementEntity::getId).toList(), MovementDirection.CREDIT).stream()
                .collect(Collectors.groupingBy(SecurityMovementEntity::getCounterpartyMovementId));
        Map<String, SecurityMovementEntity> byId = securityMovementRepository.findByEmailAndIdInAndVoidedFalse(email, creditsByDebit.values().stream()
                .flatMap(List::stream).map(SecurityMovementEntity::getCounterpartyLotId).filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(SecurityMovementEntity::getId, Function.identity()));
        List<CapitalGainsGift> gifts = new ArrayList<>();
        debits.stream()
                .sorted(Comparator.comparing(SecurityMovementEntity::getMovementDate)
                        .thenComparing(SecurityMovementEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(debit -> appendGiftsForDebit(debit, creditsByDebit, byId, gifts));
        return List.copyOf(gifts);
    }

    private void appendGiftsForDebit(SecurityMovementEntity debit, Map<String, List<SecurityMovementEntity>> creditsByDebit,
                                     Map<String, SecurityMovementEntity> movementsById, List<CapitalGainsGift> out) {
        List<SecurityMovementEntity> paired = debit.getId() == null ? List.of()
                : creditsByDebit.getOrDefault(debit.getId(), List.of()).stream()
                        .sorted(Comparator.comparing(SecurityMovementEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                        .toList();
        if (paired.isEmpty()) {
            AcquisitionMode mode = debit.getAcquisitionMode() != null ? debit.getAcquisitionMode() : AcquisitionMode.UNRECORDED;
            out.add(new CapitalGainsGift(assetTypeOf(debit, debit), mode, debit.getQuantity(), debit.getMovementDate()));
            return;
        }
        for (SecurityMovementEntity credit : paired) {
            out.add(new CapitalGainsGift(assetTypeOf(credit, debit), modeOfGivenLot(credit.getCounterpartyLotId(), movementsById),
                    credit.getQuantity(), debit.getMovementDate()));
        }
    }

    /** The asset type the gift's movements record; a gift recording none is refused, never given a guessed type. */
    private static AssetType assetTypeOf(SecurityMovementEntity movement, SecurityMovementEntity debit) {
        AssetType recorded = movement.getAssetType() != null ? movement.getAssetType() : debit.getAssetType();
        if (recorded == null) {
            throw new IllegalStateException("Gift movement " + debit.getId() + " records no asset type");
        }
        return recorded;
    }

    /**
     * How the given lot was acquired, read from the record its replay identity names (W-581): the movement that credited it,
     * or the trade that bought it or a corporate action created; {@link AcquisitionMode#UNRECORDED} when neither names it,
     * never a guessed mode.
     */
    private AcquisitionMode modeOfGivenLot(String lotIdentity, Map<String, SecurityMovementEntity> movementsById) {
        if (lotIdentity == null) {
            return AcquisitionMode.UNRECORDED;
        }
        SecurityMovementEntity movement = movementsById.get(lotIdentity);
        if (movement != null) {
            return switch (movement.getReasonCode()) {
                case ESOP_CREDIT -> AcquisitionMode.ESOP;
                case IPO_CREDIT -> AcquisitionMode.IPO;
                case GIFT, FAMILY_TRANSFER -> AcquisitionMode.GIFT;
                case OPENING_POSITION -> movement.getAcquisitionMode() != null ? movement.getAcquisitionMode()
                        : AcquisitionMode.UNRECORDED;
                default -> AcquisitionMode.UNRECORDED;
            };
        }
        return transactionRepository.findById(lotIdentity)
                .map(trade -> trade.getCorporateActionType() != null ? AcquisitionMode.CORPORATE_ACTION : AcquisitionMode.PURCHASE)
                .orElse(AcquisitionMode.UNRECORDED);
    }

    private BucketKey keyOf(TradeOutcomeEntity row, InstrumentFacts facts, Map<String, List<InstrumentValuation>> observations,
                            boolean eachSaleApart) {
        boolean individual = eachSaleApart || row.getAssetType() == AssetType.LAND_OR_BUILDING
                || !SaleValuationBasis.observationsFor(row, observations).isEmpty();
        return BucketKey.of(row, facts, maturityOf(row),
                individual ? Optional.of(row.getId()) : Optional.empty());
    }

    /** What is on file of the instruments sold, each read once. */
    private InstrumentFacts factsOf(List<TradeOutcomeEntity> rows, FinancialYear year,
                                    Map<String, TradeOutcomeRepository.RecordedEvidence> recorded) {
        Map<String, InstrumentKind> kinds = instrumentService.kindsOf(codesSold(rows, AssetType.EQUITY));
        Set<String> funds = new TreeSet<>(codesSold(rows, AssetType.MUTUAL_FUND));
        kinds.forEach((code, kind) -> {
            if (kind == InstrumentKind.EXCHANGE_TRADED_FUND) {
                funds.add(code);
            }
        });
        Map<String, FundShares> fundShares = new HashMap<>();
        funds.forEach(code -> instrumentFundSharesService.sharesFor(code, year).ifPresent(shares -> fundShares.put(code, shares)));
        Map<String, BondFacts> bondFacts = new HashMap<>();
        codesSold(rows, AssetType.BOND).forEach(code ->
                instrumentService.bondFactsOf(code).ifPresent(facts -> bondFacts.put(code, facts)));
        return new InstrumentFacts(kinds, fundShares, bondFacts, recorded);
    }

    private static Set<String> codesSold(List<TradeOutcomeEntity> rows, AssetType assetType) {
        return rows.stream().filter(row -> row.getAssetType() == assetType).map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
    }

    /**
     * The sale, where its fund's shares for the year (W-437a) or its bond's facts (W-437c, D-1088) are not registered: its term and
     * rate turn on them, so it joins no bucket and none is defaulted. Empty for a sale that lacks nothing.
     */
    private static Optional<SaleWithoutFacts> withoutFacts(TradeOutcomeEntity row, InstrumentFacts facts, FinancialYear year) {
        if (facts.isFund(row) && facts.fundSharesOf(row).isEmpty()) {
            return Optional.of(saleWithoutFacts(row, "The fund " + row.getStockCode() + " was sold in " + year.label() + " but its"
                    + " holdings shares for that year are not registered, so whether its units are equity-oriented or a"
                    + " Specified Mutual Fund's is unknown; register them at POST /api/v1/admin/portfolio/instrument-fund-shares",
                    MissingSaleFact.FUND_SHARES_NOT_REGISTERED));
        }
        if (row.getAssetType() == AssetType.BOND && facts.bondFactsOf(row).isEmpty()) {
            return Optional.of(saleWithoutFacts(row, "The bond " + row.getStockCode() + " was sold but its facts are not registered, so"
                    + " whether it is listed or a market-linked debenture is unknown; confirm the instrument with them at "
                    + InstrumentAliasService.CONFIRMATION_ROUTE, MissingSaleFact.BOND_FACTS_NOT_REGISTERED));
        }
        return Optional.empty();
    }

    private static SaleWithoutFacts saleWithoutFacts(TradeOutcomeEntity row, String missing, MissingSaleFact reason) {
        return new SaleWithoutFacts(row.getAssetType(), row.getStockCode(), BucketKey.transferredOnOf(row), row.getSellQuantity(), missing,
                reason, Optional.ofNullable(row.getSourceSellTransactionId()), Optional.ofNullable(row.getStockName()));
    }

    /** What is on file of the instruments sold in one year, by stock code; a kind only of those traded as a share. */
    private record InstrumentFacts(Map<String, InstrumentKind> kinds, Map<String, FundShares> fundShares, Map<String, BondFacts> bondFacts,
                                   Map<String, TradeOutcomeRepository.RecordedEvidence> recorded) {

        Optional<InstrumentKind> kindOf(TradeOutcomeEntity row) {
            return row.getAssetType() == AssetType.EQUITY && row.getStockCode() != null ? Optional.ofNullable(kinds.get(row.getStockCode()))
                    : Optional.empty();
        }

        boolean isFund(TradeOutcomeEntity row) {
            return row.getAssetType() == AssetType.MUTUAL_FUND || kindOf(row).equals(Optional.of(InstrumentKind.EXCHANGE_TRADED_FUND));
        }

        Optional<FundShares> fundSharesOf(TradeOutcomeEntity row) {
            return isFund(row) ? Optional.ofNullable(fundShares.get(row.getStockCode())) : Optional.empty();
        }

        Optional<BondFacts> bondFactsOf(TradeOutcomeEntity row) {
            return row.getAssetType() == AssetType.BOND ? Optional.ofNullable(bondFacts.get(row.getStockCode())) : Optional.empty();
        }
    }

    /** A gold bond's maturity, from the registry where its lot recorded none, as an allotted one does (W-540q12); any other row's own. */
    private Optional<LocalDate> maturityOf(TradeOutcomeEntity row) {
        Optional<LocalDate> recorded = Optional.ofNullable(row.getMaturityDate());
        return row.getAssetType() == AssetType.GOLD_BOND
                ? instrumentService.maturityOf(row.getStockCode(), recorded) : recorded;
    }

    /** Each sale that rests on an opening of unknown cost, once however many such lots it took, with the units they gave (W-741). */
    private static List<SaleWithoutFacts> withoutKnownCost(List<TradeOutcomeEntity> rows) {
        return bySale(rows.stream().filter(CapitalGainsSummaryService::hasUnknownCost)).map(sale -> {
            TradeOutcomeEntity first = sale.getFirst();
            double quantity = sale.stream().mapToDouble(TradeOutcomeEntity::getSellQuantity).sum();
            return new SaleWithoutFacts(first.getAssetType(), first.getStockCode(), BucketKey.transferredOnOf(first), quantity,
                    "The sale of " + SaleShortfall.wholeOrDecimal(quantity) + " " + first.getStockCode() + " on " + first.getSellDate()
                            + " rests on an opening of unknown cost; state its cost to compute this year",
                    MissingSaleFact.COST_NOT_KNOWN, Optional.ofNullable(first.getSourceSellTransactionId()),
                    Optional.ofNullable(first.getStockName()));
        }).toList();
    }

    private static boolean hasUnknownCost(TradeOutcomeEntity row) {
        return row.getCostEvidence() == CostEvidence.UNKNOWN_COST;
    }

    /** The rows gathered by the sale they are part of; a row naming no sale is its own. */
    private static Stream<List<TradeOutcomeEntity>> bySale(Stream<TradeOutcomeEntity> rows) {
        return rows.collect(Collectors.groupingBy(row -> row.saleId(),
                LinkedHashMap::new, Collectors.toList())).values().stream();
    }

    /** Each sale whose charges on a side kept no breakdown, once however many lots it took, with the amounts to break down (W-643). */
    private static List<SaleWithoutFacts> withoutChargesByCode(List<TradeOutcomeEntity> rows) {
        return bySale(rows.stream().filter(CapitalGainsSummaryService::withoutBreakup))
                .map(CapitalGainsSummaryService::saleWithoutChargesByCode).toList();
    }

    private static SaleWithoutFacts saleWithoutChargesByCode(List<TradeOutcomeEntity> sale) {
        TradeOutcomeEntity first = sale.getFirst();
        double bought = TMoney.sum(sale.stream().filter(row -> withoutBreakup(row.getBuyBrokerCharges(), row.getBuyChargeBreakup()))
                .map(TradeOutcomeEntity::getBuyBrokerCharges).toList());
        double sold = TMoney.sum(sale.stream().filter(row -> withoutBreakup(row.getSellBrokerCharges(), row.getSellChargeBreakup()))
                .map(TradeOutcomeEntity::getSellBrokerCharges).toList());
        String where = first.getSourceSellTransactionId() == null ? "" : "; enter them by code at POST /api/v1/me/portfolio/transactions/"
                + first.getSourceSellTransactionId() + "/charges-by-code, or record the sale again once a rate card prices it";
        return new SaleWithoutFacts(first.getAssetType(), first.getStockCode(), BucketKey.transferredOnOf(first),
                sale.stream().mapToDouble(TradeOutcomeEntity::getSellQuantity).sum(), "The sale of " + first.getStockCode() + " on "
                + first.getSellDate() + " bore charges recorded without a breakdown, ₹" + bought + " on its purchase and ₹" + sold
                + " on its sale, so which of them reduce the gain is unknown" + where,
                MissingSaleFact.CHARGES_WITHOUT_BREAKDOWN, Optional.ofNullable(first.getSourceSellTransactionId()),
                Optional.ofNullable(first.getStockName()));
    }

    private static boolean withoutBreakup(TradeOutcomeEntity row) {
        return withoutBreakup(row.getBuyBrokerCharges(), row.getBuyChargeBreakup())
                || withoutBreakup(row.getSellBrokerCharges(), row.getSellChargeBreakup());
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
            Optional<BondFacts> bondFacts, Optional<InstrumentKind> instrumentKind, Optional<PropertyKind> propertyKind,
            Optional<Double> stampDutyValueRupees,
            Optional<PropertyAgreement> agreement, List<PropertyImprovement> improvements, Optional<PropertyValuation> valuation,
            Optional<PropertyPreviousOwner> previousOwner, Optional<Double> taxedOnReceiptRupees, SttEvidence sttOnAcquisition, SttEvidence sttOnTransfer,
            TradeVenue acquisitionVenue, TradeVenue transferVenue, Acquisition acquisition, LocalDate acquiredOn,
            AcquisitionDateBound acquiredOnBound, PreviousOwnerAcquisition previousOwnerAcquisition,
            LocalDate transferredOn, Optional<LocalDate> maturesOn, Optional<CorporateActionType> disposalCorporateAction) {

        static BucketKey of(TradeOutcomeEntity row, InstrumentFacts facts, Optional<LocalDate> maturesOn, Optional<String> saleId) {
            // A receiving broker may have only the transfer date and route. Use the original credit behind its custody links.
            Optional<TradeOutcomeRepository.RecordedEvidence> source = Optional.ofNullable(row.getSourceBuyEntryId())
                    .map(facts.recorded()::get);
            AcquisitionMode mode = source.map(TradeOutcomeRepository.RecordedEvidence::getMode)
                    .map(AcquisitionMode::valueOf).orElse(row.getAcquisitionMode());
            AcquisitionDateBound bound = source.map(TradeOutcomeRepository.RecordedEvidence::getDateBound)
                    .map(AcquisitionDateBound::valueOf).orElse(row.getAcquisitionDateBound() == null
                            ? AcquisitionDateBound.EXACT : row.getAcquisitionDateBound());
            PreviousOwnerAcquisition previousOwnerAcquisition = source.map(TradeOutcomeRepository.RecordedEvidence::getPriorRoute)
                    .map(PreviousOwnerAcquisition::valueOf).orElse(row.getPreviousOwnerAcquisition() == null
                            ? PreviousOwnerAcquisition.UNSTATED : row.getPreviousOwnerAcquisition());
            boolean fund = facts.isFund(row);
            return new BucketKey(row.getAssetType(), saleId,
                    facts.fundSharesOf(row), facts.bondFactsOf(row), facts.kindOf(row), Optional.ofNullable(row.getPropertyKind()),
                    Optional.ofNullable(row.getStampDutyValue()),
                    Optional.ofNullable(row.getAgreement()),
                    row.getImprovements() == null ? List.of() : List.copyOf(row.getImprovements()),
                    PropertyValuation.storedOn(row),
                    Optional.ofNullable(row.getPreviousOwner()),
                    Optional.ofNullable(row.getTaxedOnReceipt()),
                    sttEvidenceOf(fund, row.getBuyChargeBreakup()),
                    sttEvidenceOf(fund, row.getSellChargeBreakup()),
                    TradeVenue.stored(row.getBuyExchangeName(), row.getBuySegment()),
                    TradeVenue.stored(row.getSellExchangeName(), row.getSellSegment()),
                    Acquisition.stored(mode, row.getAcquisitionCorporateAction()),
                    acquiredOnOf(row), bound, previousOwnerAcquisition, transferredOnOf(row), maturesOn,
                    Optional.ofNullable(row.getDisposalCorporateAction()));
        }

        CapitalGainsBucket bucket(CapitalGainsAmounts amounts) {
            return new CapitalGainsBucket(assetType, fundShares, bondFacts, instrumentKind, propertyKind, sttOnAcquisition,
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
     * records nothing (D-292). A fund's card skips the line when the scheme has no charge profile, so there its absence records
     * nothing either (D-1633); nor does an exchange-traded fund's, charged on its sale alone and not at all without its holdings shares (W-651).
     */
    private static SttEvidence sttEvidenceOf(boolean fund, Map<String, Double> breakup) {
        if (breakup == null || breakup.isEmpty()) {
            return SttEvidence.UNKNOWN;
        }
        Double levied = breakup.get(STT);
        if (levied == null) {
            return fund ? SttEvidence.UNKNOWN : SttEvidence.NOT_PAID;
        }
        return levied > 0 ? SttEvidence.PAID : SttEvidence.LEVIED_NIL;
    }

    /** {@code trade_outcomes:} and a digest of the rows read, so a later read of changed rows names another run. */
    private static String referenceOf(List<TradeOutcomeEntity> rows, Map<Integer, SaleValuations> valuations,
            List<CapitalGainsGift> giftsMade) {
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
                .filter(entry -> !entry.getValue().observations().isEmpty()
                        || !entry.getValue().unavailable().isEmpty()
                        || !entry.getValue().notListedOn().isEmpty()
                        || entry.getValue().offer().isPresent() || entry.getValue().choice().isPresent())
                .map(entry -> entry.getKey() + ":" + entry.getValue().stockCodes()
                        + entry.getValue().observations() + new TreeMap<>(entry.getValue().unavailable())
                        + (entry.getValue().notListedOn().isEmpty() ? "" : entry.getValue().notListedOn())
                        + entry.getValue().offer().map(Object::toString).orElse("")
                        + entry.getValue().choice().map(Object::toString).orElse(""))
                .collect(Collectors.joining("\n", "\n", ""));
        String gifted = giftsMade.isEmpty() ? "" : "\ngifts:" + giftsMade;
        String base = valued.isBlank() ? material : material + valued;
        return "trade_outcomes:" + TradeFingerprint.sha256(base + gifted);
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
