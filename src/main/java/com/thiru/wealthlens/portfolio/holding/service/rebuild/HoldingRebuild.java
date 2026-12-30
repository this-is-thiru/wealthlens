package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult.Figures;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult.LotFigure;
import com.thiru.wealthlens.portfolio.holding.dto.ShortSale;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.HoldingCorrectionService;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces one holding's stored lots and sale rows by its replay, and the holder's P&amp;L gains of every year they touch by the
 * year's rows, in one transaction (W-540d2a, W-540d Q2 a). Nothing is priced again, so a trade's charges, and the year's charge
 * summary, stay as they were. A holding whose replay the dry run cannot trust is refused, and one holding a trade of the removed V1
 * flow is refused so that history checked by hand is never rewritten (Q-d2a a); the answer then lists what a rebuild would change.
 * Its replay reads non-voided custody transfers for the key through the dry run's snapshot (W-525b).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class HoldingRebuild {

    private final HoldingRebuildDryRun dryRun;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final ProfitAndLossService profitAndLossService;
    private final HoldingCorrectionService holdingCorrectionService;
    private final HoldingKeyLock holdingKeyLock;
    private final InstrumentService instrumentService;

    /**
     * Rebuilds the key under its own lock and then every other key of its family, re-read once the locks are held (W-540m): an
     * admin rebuild then cannot race a trade on the same key, and a multi-key family is read only after it is locked.
     */
    public HoldingRebuildResult rebuild(UserMail userMail, HoldingKey key) {
        String email = userMail.getEmail();
        holdingKeyLock.holdFor(key);
        FamilyReplay family = familyOf(email, key);
        family.family().stream().sorted(HoldingKey.READING_ORDER).forEach(holdingKeyLock::holdFor);
        return applyPrepared(key, familyOf(email, key), true);
    }

    private FamilyReplay familyOf(String email, HoldingKey key) {
        return dryRun.familyOf(email, key).orElseThrow(() -> new IllegalArgumentException("The user holds no entry, lot"
                + " or sale row of " + key.stockCode() + " at " + key.brokerName() + " for that account holder"));
    }

    /** Applies a replay prepared under the holding locks, recording corrections for historical changes. */
    public HoldingRebuildResult applyPrepared(HoldingKey key, FamilyReplay family, boolean historicalCorrection) {
        String email = key.email();
        Figures stored = figures(family.storedLots(), family.storedRows());
        Optional<Refusal> refusal = refusalOf(family);
        if (refusal.isPresent()) {
            return refused(refusal.get().status(), refusal.get().reason(), family, stored);
        }
        if (family.differences().isEmpty()) {
            return new HoldingRebuildResult(HoldingRebuildStatus.UNCHANGED, null, family.differences(), stored, stored, List.of());
        }
        if (historicalCorrection) {
            write(email, key.accountHolderId(), family);
        } else {
            writeOpeningLots(family);
        }
        Set<String> familyStocks = family.family().stream().map(HoldingKey::stockCode).collect(Collectors.toSet());
        List<AssetEntity> familyLots = portfolioRepository.findByEmailAndStockCodeIn(email, familyStocks).stream()
                .filter(lot -> family.family().contains(HoldingKey.of(lot))).toList();
        List<TradeOutcomeEntity> familyRows = tradeOutcomeRepository.findByEmailAndStockCodeIn(email, familyStocks).stream()
                .filter(row -> row.getAssetType() != AssetType.LAND_OR_BUILDING)
                .filter(row -> key.accountHolderId().equals(row.getAccountHolderId()))
                .filter(row -> family.family().contains(HoldingKey.of(row))).toList();
        Figures after = figures(familyLots, familyRows);
        if (historicalCorrection) {
            recordCorrections(email, family, familyLots, familyRows);
        }
        log.info("Rebuilt a holding: {} differences replaced", family.differences().size());
        return new HoldingRebuildResult(HoldingRebuildStatus.REBUILT, null, family.differences(), stored, after, List.of());
    }

    public record Refusal(HoldingRebuildStatus status, String reason) {
    }

    /** The write guards are also used by the corporate action preflight. */
    public static Optional<Refusal> refusalOf(FamilyReplay family) {
        if (family.notReplayed().isPresent()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, family.notReplayed().get()));
        }
        if (!family.replayed().refusedActions().isEmpty()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_NOT_REPLAYED,
                    String.join("; ", family.replayed().refusedActions().values())));
        }
        if (!family.replayed().refusedMovedLots().isEmpty()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_MOVED_LOTS,
                    String.join("; ", family.replayed().refusedMovedLots().values())));
        }
        if (family.hasV1OrFlowlessTrade()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_V1_FLOW, "the holding holds a trade of the removed V1 flow,"
                    + " or one recorded before trades named their flow; its history is kept as stored"));
        }
        if (!family.replayed().refusedSales().isEmpty()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, "the replay cannot take a sale: "
                    + family.replayed().refusedSales()));
        }
        if (family.replayed().lots().isEmpty() && !family.storedLots().isEmpty() && !family.hasTrades()) {
            return Optional.of(new Refusal(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, "the holding has lots but no recorded trade to replay"
                    + " them from; its history is kept as stored"));
        }
        return Optional.empty();
    }

    /**
     * One correction per key the rebuild changed, in the same transaction as the write (W-540d2b, Q-d2b1 a): the keys its own
     * differences name. A key the rebuild left as it was gets none, and a rebuild that changed nothing never reaches here.
     */
    private void recordCorrections(String email, FamilyReplay family, List<AssetEntity> afterLots, List<TradeOutcomeEntity> afterRows) {
        Set<HoldingKey> changed = family.differences().stream()
                .map(difference -> new HoldingKey(email, difference.stockCode(), difference.brokerName(), difference.accountHolderId()))
                .collect(Collectors.toCollection(() -> new TreeSet<>(HoldingKey.READING_ORDER)));
        for (HoldingKey key : changed) {
            holdingCorrectionService.record(email, new HoldingCorrectionDraft(key.accountHolderId(), key.stockCode(),
                    key.brokerName(), fromDateOf(key, family), heldQuantityOf(family.storedLots(), key),
                    heldQuantityOf(afterLots, key), gainsOf(family.storedRows(), key), gainsOf(afterRows, key),
                    changedSaleYearsOf(family, afterRows, key)));
        }
    }

    /**
     * The date the key's correction covers from: its earliest entry on either side — a replayed lot (which keeps a sold lot's buy
     * date), a stored lot, or a stored row's buy date. A key of a family can change with no replayed lot of its own, when the
     * replay removes what was stored under it, so the stored side counts too.
     */
    private static LocalDate fromDateOf(HoldingKey key, FamilyReplay family) {
        Stream<LocalDate> lotDates = Stream.concat(family.replayed().lots().stream(), family.storedLots().stream())
                .filter(lot -> key.equals(HoldingKey.of(lot))).map(AssetEntity::getTransactionDate);
        Stream<LocalDate> rowDates = family.storedRows().stream().filter(row -> key.equals(HoldingKey.of(row)))
                .map(TradeOutcomeEntity::getBuyDate);
        return Stream.concat(lotDates, rowDates).filter(Objects::nonNull).min(Comparator.naturalOrder())
                .orElseThrow(() -> new IllegalStateException("A rebuilt key " + key.stockCode()
                        + " has no entry on either side, so the rebuild could not have changed it"));
    }

    private static double heldQuantityOf(List<AssetEntity> lots, HoldingKey key) {
        return lots.stream().filter(lot -> key.equals(HoldingKey.of(lot)))
                .filter(lot -> lot.getQuantity() != null && !DoubleUtil.equal(0, lot.getQuantity()))
                .mapToDouble(AssetEntity::getQuantity).sum();
    }

    private static Map<String, Double> gainsOf(List<TradeOutcomeEntity> rows, HoldingKey key) {
        Map<String, Double> gains = new TreeMap<>();
        rows.stream().filter(row -> key.equals(HoldingKey.of(row)))
                .forEach(row -> gains.merge(yearOf(row.getSellDate()), row.getNetProfit(), TMoney::add));
        return gains;
    }

    /** The years, before and after, of the key's sales whose rows the comparison found different in any fact (W-619). */
    private static Set<String> changedSaleYearsOf(FamilyReplay family, List<TradeOutcomeEntity> afterRows, HoldingKey key) {
        Set<String> changedSales = family.differences().stream()
                .filter(difference -> difference.kind() == HoldingDifferenceKind.OUTCOME)
                .map(HoldingDifference::id).collect(Collectors.toSet());
        return Stream.concat(family.storedRows().stream(), afterRows.stream())
                .filter(row -> key.equals(HoldingKey.of(row)) && changedSales.contains(HoldingComparison.saleOf(row)))
                .map(row -> yearOf(row.getSellDate())).collect(Collectors.toCollection(TreeSet::new));
    }

    private void write(String email, String holderId, FamilyReplay family) {
        List<AssetEntity> lots = family.replayed().lots().stream().filter(lot -> !DoubleUtil.equal(0, lot.getQuantity())).toList();
        List<TradeOutcomeEntity> rows = family.replayed().rowsBySale().values().stream().flatMap(List::stream)
                .map(context -> outcomeOf(email, context))
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate).thenComparing(TradeOutcomeEntity::getSourceSellTransactionId)
                        .thenComparing(TradeOutcomeEntity::getSourceBuyLotId)).toList();
        Set<String> years = new TreeSet<>();
        family.storedRows().forEach(row -> years.add(yearOf(row.getSellDate())));
        rows.forEach(row -> years.add(yearOf(row.getSellDate())));

        tradeOutcomeRepository.deleteAll(family.storedRows());
        portfolioRepository.deleteAll(family.storedLots());
        portfolioRepository.flush();
        instrumentService.requireTypes(lots);
        portfolioRepository.saveAll(lots);
        tradeOutcomeRepository.saveAll(rows);
        portfolioRepository.flush();

        List<TradeOutcomeEntity> holderRows = tradeOutcomeRepository.findMarketSales(email, holderId, null, null);
        for (String year : years) {
            profitAndLossService.recomputeGains(email, holderId, year,
                    holderRows.stream().filter(row -> year.equals(yearOf(row.getSellDate()))).toList());
        }
    }

    private void writeOpeningLots(FamilyReplay family) {
        Map<String, AssetEntity> storedByBuy = family.storedLots().stream().collect(Collectors.toMap(
                lot -> lot.getBuyTransactionIds().isEmpty() ? lot.getId() : lot.getBuyTransactionIds().getFirst(),
                lot -> lot));
        List<AssetEntity> lots = family.replayed().lots().stream().filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                .map(lot -> updateOpeningLot(storedByBuy.get(lot.getId()), lot)).toList();
        portfolioRepository.saveAll(lots);
        Set<String> kept = lots.stream().map(AssetEntity::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        List<AssetEntity> removed = family.storedLots().stream().filter(lot -> !kept.contains(lot.getId())).toList();
        if (!removed.isEmpty()) {
            portfolioRepository.deleteAll(removed);
        }
    }

    private static AssetEntity updateOpeningLot(AssetEntity stored, AssetEntity replayed) {
        if (stored == null) {
            return replayed;
        }
        // A demerger renames the parent to the main stock and splits its buy charges; a split or bonus leaves the code alone.
        stored.setStockCode(replayed.getStockCode());
        stored.setStockName(replayed.getStockName());
        stored.setQuantity(replayed.getQuantity());
        stored.setPrice(replayed.getPrice());
        stored.setAvailableFrom(replayed.getAvailableFrom());
        stored.setCostEvidence(replayed.getCostEvidence());
        stored.setAcquisitionDateBound(replayed.getAcquisitionDateBound());
        stored.setPreviousOwnerAcquisition(replayed.getPreviousOwnerAcquisition());
        stored.setBrokerCharges(replayed.getBrokerCharges());
        stored.setMiscCharges(replayed.getMiscCharges());
        stored.setAllocatedBuyCharges(replayed.getAllocatedBuyCharges());
        stored.setAllocatedBuyMiscCharges(replayed.getAllocatedBuyMiscCharges());
        stored.setBuyChargeBreakup(replayed.getBuyChargeBreakup());
        Set<String> existing = stored.getCorporateActions().stream().map(action -> action.getId()).collect(Collectors.toSet());
        replayed.getCorporateActions().stream().filter(action -> !existing.contains(action.getId()))
                .forEach(stored.getCorporateActions()::add);
        return stored;
    }

    private static TradeOutcomeEntity outcomeOf(String email, TradeOutcomeContext context) {
        TradeOutcomeEntity entity = TJsonMapper.copy(context, TradeOutcomeEntity.class);
        entity.setEmail(email);
        return entity;
    }

    private HoldingRebuildResult refused(HoldingRebuildStatus status, String reason, FamilyReplay family, Figures stored) {
        // A holding that was not replayed at all has no replay to read them from
        List<ShortSale> shortSales = family.notReplayed().isPresent() ? List.of() : family.replayed().shortSales();
        return new HoldingRebuildResult(status, reason, family.differences(), stored, stored, named(shortSales));
    }

    private List<ShortSale> named(List<ShortSale> sales) {
        if (sales.isEmpty()) {
            return sales;
        }
        Map<String, String> names = instrumentService.namesOf(sales.stream().map(ShortSale::stockCode).collect(Collectors.toSet()));
        return sales.stream().map(sale -> sale.withStockName(names.get(sale.stockCode()))).toList();
    }

    private static Figures figures(List<AssetEntity> lots, List<TradeOutcomeEntity> rows) {
        List<LotFigure> open = lots.stream().filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                .sorted(Comparator.comparing(AssetEntity::getTransactionDate).thenComparing(AssetEntity::getId))
                .map(lot -> new LotFigure(lot.getStockCode(), lot.getBrokerName(), lot.getQuantity(), lot.getPrice())).toList();
        Map<String, Double> gains = new TreeMap<>();
        rows.forEach(row -> gains.merge(yearOf(row.getSellDate()), row.getNetProfit(), TMoney::add));
        return new Figures(open, gains);
    }

    private static String yearOf(LocalDate sellDate) {
        return FinancialYear.containing(sellDate).label();
    }
}
