package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.ProfitAndLossRebuildResponse;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.entity.model.ReportModel;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossService.InternalContext;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rebuilds one login's profit and loss per account holder and year from the stored facts it was folded from (W-505a, D-1276 C2a):
 * gains from the trade-outcome rows a sale recorded, charges from the buy and sell charges recorded with them; a property sale's
 * row and an AMC charge were never folded, so they are left out here too. Before it replaces anything it checks, per year, that
 * the rebuilt rows sum to the stored ones (a row from before W-505a holds SELF and OUTSOURCED together) to the paisa, each figure
 * the exact sum of its sales rounded once (W-508), and refuses
 * the whole login otherwise. A year with one stored row, nothing in its OUTSOURCED bucket and every sale one holder's is not
 * recomputed: its row is kept as stored and names that holder (W-510). A second run finds the rows already agree and writes nothing. A one-time operation, removed by W-507.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class ProfitAndLossRebuild {

    private static final Set<ChargeEvent> FOLDED_EVENTS = Set.of(ChargeEvent.BUY, ChargeEvent.SELL);

    private final ProfitAndLossRepository profitAndLossRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final PortfolioRepository portfolioRepository;
    private final UserChargeRepository userChargeRepository;
    private final Clock clock;

    public ProfitAndLossRebuildResponse rebuild(String email, boolean dryRun) {
        List<ProfitAndLossEntity> stored = profitAndLossRepository.findAllByEmail(email);
        Map<RowKey, ProfitAndLossEntity> rebuilt = rebuiltFromFacts(email);
        Map<String, String> kept = keptYears(stored, rebuilt);
        List<ProfitAndLossEntity> split = stored.stream().filter(row -> !kept.containsKey(yearOf(row))).toList();
        Map<RowKey, ProfitAndLossEntity> rebuiltSplit = rebuilt.entrySet().stream()
                .filter(entry -> !kept.containsKey(entry.getKey().financialYear()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        List<String> differences = differences(split, rebuiltSplit);
        int legacyRows = (int) stored.stream().filter(row -> row.getAccountHolderId() == null).count();
        if (!differences.isEmpty()) {
            if (!dryRun) {
                throw new BadRequestException("The profit and loss cannot be rebuilt by holder, nothing was changed: "
                        + String.join("; ", differences));
            }
            return new ProfitAndLossRebuildResponse(false, legacyRows, rebuilt.size(), differences);
        }
        boolean agrees = legacyRows == 0 && totalsByRow(split).equals(totalsByRow(rebuiltSplit));
        if (dryRun || agrees) {
            return new ProfitAndLossRebuildResponse(false, legacyRows, rebuilt.size(), differences);
        }
        relabel(stored, kept);
        replace(split, rebuiltSplit);
        log.info("Rebuilt the profit and loss by holder: {} rows from before W-505a replaced by {}", legacyRows, rebuilt.size());
        return new ProfitAndLossRebuildResponse(true, legacyRows, rebuilt.size(), differences);
    }

    /**
     * The years kept as stored, each with the holder it is now filed under: one stored row, nothing in its OUTSOURCED bucket, and
     * every sale of the year one holder's. Nothing is split there, so nothing is recomputed: the live fold rounded its running
     * totals after every sale and no single sum reproduces them to the paisa, while the row as stored is the figure the owner
     * has seen (W-510).
     */
    private static Map<String, String> keptYears(List<ProfitAndLossEntity> stored, Map<RowKey, ProfitAndLossEntity> rebuilt) {
        Map<String, List<ProfitAndLossEntity>> storedByYear = stored.stream().collect(Collectors.groupingBy(ProfitAndLossRebuild::yearOf));
        Map<String, Set<String>> holdersByYear = rebuilt.keySet().stream().collect(Collectors.groupingBy(RowKey::financialYear,
                Collectors.mapping(RowKey::holderId, Collectors.toSet())));
        Map<String, String> kept = new HashMap<>();
        storedByYear.forEach((year, rows) -> {
            Set<String> holders = holdersByYear.getOrDefault(year, Set.of());
            if (rows.size() != 1 || holders.size() != 1 || !Totals.of(rows.getFirst().getOutSourcedRealisedProfits()).isNil()) {
                return;
            }
            String holder = holders.iterator().next();
            String named = rows.getFirst().getAccountHolderId();
            if (named == null || named.equals(holder)) {
                kept.put(year, holder);
            }
        });
        return kept;
    }

    /** Names the holder on each kept year's row from before W-505a; its figures stay as stored. */
    private void relabel(List<ProfitAndLossEntity> stored, Map<String, String> kept) {
        stored.stream().filter(row -> row.getAccountHolderId() == null && kept.containsKey(yearOf(row))).forEach(row -> {
            row.setAccountHolderId(kept.get(yearOf(row)));
            profitAndLossRepository.save(row);
        });
    }

    private static String yearOf(ProfitAndLossEntity row) {
        return String.valueOf(row.getFinancialYear());
    }

    private Map<RowKey, ProfitAndLossEntity> rebuiltFromFacts(String email) {
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        Map<RowKey, ProfitAndLossEntity> rows = new HashMap<>();
        List<TradeOutcomeEntity> sold = tradeOutcomeRepository.findByEmail(email).stream()
                .filter(row -> row.getSourceSellTransactionId() != null).toList();
        Map<String, AssetType> lotTypes = lotTypes(sold);
        Map<ReportModel, List<InternalContext>> salesByReport = new IdentityHashMap<>();
        for (TradeOutcomeEntity row : sold) {
            AssetType assetType = Optional.ofNullable(row.getAssetType())
                    .or(() -> Optional.ofNullable(lotTypes.get(row.getSourceBuyLotId())))
                    .orElseThrow(() -> new BadRequestException("Neither the sale of " + row.getStockCode() + " on "
                            + row.getSellDate() + " nor its lot records an asset type, so its profit cannot be filed"));
            ProfitAndLossEntity target = rowOf(rows, email, row.getAccountHolderId(), row.getSellDate());
            TradeOutcomeContext context = asContext(row);
            ProfitAndLossService.foldSale(target, context, assetType, nowUtc);
            InternalContext figures = InternalContext.of(context, row.getSellDate(), assetType, row.getSegment());
            reportsOf(target, figures).forEach(report -> salesByReport.computeIfAbsent(report, _ -> new ArrayList<>()).add(figures));
        }
        salesByReport.forEach(ProfitAndLossRebuild::sumExactly);
        for (UserChargeEntity charge : userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(email)) {
            if (FOLDED_EVENTS.contains(charge.getEvent()) && !charge.getAmountByCode().isEmpty()) {
                ProfitAndLossService.foldCharges(rowOf(rows, email, charge.getAccountHolderId(), charge.getTransactionDate()),
                        charge.getTransactionDate(), charge.getAmountByCode(), nowUtc);
            }
        }
        return rows;
    }

    /** The year's report for the sale's asset type and segment, its month's and its fortnight's: the three the fold added it to. */
    private static List<ReportModel> reportsOf(ProfitAndLossEntity row, InternalContext sale) {
        FinancialReport year = ProfitAndLossService.splitReport(row.getRealisedProfits(), sale.assetType(), sale.segment());
        MonthlyReport month = year.getMonthlyReport().get(sale.sellDate().getMonth());
        return List.of(year, month, ProfitAndLossService.fortnightOf(month, sale.sellDate()));
    }

    /**
     * Replaces a report's five figures, which the fold rounded to the paisa after every sale, by the exact sum of its sales rounded
     * once: rounding as it goes drifts by a paisa over a few sales that carry fractions of one, so a year stored as the exact sum
     * would be refused as different (W-508).
     */
    private static void sumExactly(ReportModel report, List<InternalContext> sales) {
        report.setPurchaseAmount(TMoney.sum(sales.stream().map(InternalContext::purchaseAmount).toList()));
        report.setSellAmount(TMoney.sum(sales.stream().map(InternalContext::sellAmount).toList()));
        report.setProfit(TMoney.sum(sales.stream().map(InternalContext::profit).toList()));
        report.setBrokerage(TMoney.sum(sales.stream().map(InternalContext::brokerage).toList()));
        report.setMiscCharges(TMoney.sum(sales.stream().map(InternalContext::miscCharges).toList()));
    }

    private Map<String, AssetType> lotTypes(List<TradeOutcomeEntity> sold) {
        Set<String> untyped = sold.stream().filter(row -> row.getAssetType() == null).map(TradeOutcomeEntity::getSourceBuyLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        return portfolioRepository.findAllById(untyped).stream().filter(lot -> lot.getAssetType() != null)
                .collect(Collectors.toMap(AssetEntity::getId, AssetEntity::getAssetType));
    }

    private static ProfitAndLossEntity rowOf(Map<RowKey, ProfitAndLossEntity> rows, String email, String holderId, LocalDate date) {
        RowKey key = new RowKey(holderId, FinancialYear.containing(date).label());
        return rows.computeIfAbsent(key, k -> new ProfitAndLossEntity(email, k.holderId(), k.financialYear()));
    }

    /** The figures {@code ProfitAndLossService.recordSale} folds from a sale's row. */
    private static TradeOutcomeContext asContext(TradeOutcomeEntity row) {
        return TradeOutcomeContext.builder()
                .corporateActionAdjustedBuyPrice(row.getCorporateActionAdjustedBuyPrice())
                .buyQuantity(row.getBuyQuantity())
                .sellPrice(row.getSellPrice())
                .sellQuantity(row.getSellQuantity())
                .netProfit(row.getNetProfit())
                .buyBrokerCharges(row.getBuyBrokerCharges())
                .sellBrokerCharges(row.getSellBrokerCharges())
                .buyMiscCharges(row.getBuyMiscCharges())
                .sellMiscCharges(row.getSellMiscCharges())
                .sellDate(row.getSellDate())
                .segment(row.getSegment())
                .build();
    }

    /** Each year whose stored rows and rebuilt rows disagree, naming the figure and both amounts. */
    private static List<String> differences(List<ProfitAndLossEntity> stored, Map<RowKey, ProfitAndLossEntity> rebuilt) {
        Map<String, Totals> storedByYear = new TreeMap<>();
        stored.forEach(row -> storedByYear.merge(String.valueOf(row.getFinancialYear()), Totals.of(row.getRealisedProfits())
                .plus(Totals.of(row.getOutSourcedRealisedProfits())), Totals::plus));
        Map<String, Totals> rebuiltByYear = new TreeMap<>();
        rebuilt.forEach((key, row) -> rebuiltByYear.merge(key.financialYear(), Totals.of(row.getRealisedProfits()), Totals::plus));
        Set<String> years = new TreeSet<>(storedByYear.keySet());
        years.addAll(rebuiltByYear.keySet());
        List<String> differences = new ArrayList<>();
        for (String year : years) {
            Map<String, Long> was = storedByYear.getOrDefault(year, Totals.NONE).figures();
            Map<String, Long> now = rebuiltByYear.getOrDefault(year, Totals.NONE).figures();
            Set<String> figures = new TreeSet<>(was.keySet());
            figures.addAll(now.keySet());
            figures.stream().filter(figure -> was.getOrDefault(figure, 0L).longValue() != now.getOrDefault(figure, 0L).longValue())
                    .forEach(figure -> differences.add(year + " " + figure + ": stored " + rupees(was.getOrDefault(figure, 0L))
                            + ", rebuilt " + rupees(now.getOrDefault(figure, 0L))));
        }
        return differences;
    }

    private static Map<RowKey, Map<String, Long>> totalsByRow(List<ProfitAndLossEntity> stored) {
        return stored.stream().collect(Collectors.toMap(row -> new RowKey(row.getAccountHolderId(), row.getFinancialYear()),
                row -> Totals.of(row.getRealisedProfits()).figures()));
    }

    private static Map<RowKey, Map<String, Long>> totalsByRow(Map<RowKey, ProfitAndLossEntity> rebuilt) {
        return rebuilt.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> Totals.of(entry.getValue().getRealisedProfits()).figures()));
    }

    /** Updates a holder's stored row in place, so the unique index never sees two rows for one holder and year at once. */
    private void replace(List<ProfitAndLossEntity> stored, Map<RowKey, ProfitAndLossEntity> rebuilt) {
        Map<RowKey, ProfitAndLossEntity> holderRows = stored.stream().filter(row -> row.getAccountHolderId() != null)
                .collect(Collectors.toMap(row -> new RowKey(row.getAccountHolderId(), row.getFinancialYear()), row -> row));
        rebuilt.forEach((key, row) -> {
            ProfitAndLossEntity target = holderRows.getOrDefault(key, row);
            target.setRealisedProfits(row.getRealisedProfits());
            target.setOutSourcedRealisedProfits(null);
            profitAndLossRepository.save(target);
        });
        profitAndLossRepository.deleteAll(stored.stream()
                .filter(row -> row.getAccountHolderId() == null || !rebuilt.containsKey(new RowKey(row.getAccountHolderId(),
                        row.getFinancialYear())))
                .toList());
    }

    private static String rupees(long paise) {
        return "₹" + BigDecimal.valueOf(paise, 2).toPlainString();
    }

    private record RowKey(String holderId, String financialYear) {
    }

    /** A year's figures in paise: the five gains figures over every asset type and segment, and each charge code. */
    private record Totals(Map<String, Long> figures) {

        static final Totals NONE = new Totals(Map.of());

        static Totals of(RealisedProfits profits) {
            Map<String, Long> figures = new TreeMap<>();
            if (profits == null) {
                return new Totals(figures);
            }
            Optional.ofNullable(profits.getGainsByAssetAndSegment()).ifPresent(split -> split.values().forEach(bySegment ->
                    bySegment.values().forEach(report -> add(figures, report))));
            Optional.ofNullable(profits.getYearlyChargeSummary()).ifPresent(yearly -> yearly.getAmountByCode()
                    .forEach((code, amount) -> figures.merge("charge " + code, paise(amount), Long::sum)));
            return new Totals(figures);
        }

        private static void add(Map<String, Long> figures, FinancialReport report) {
            figures.merge("purchase", paise(report.getPurchaseAmount()), Long::sum);
            figures.merge("sale", paise(report.getSellAmount()), Long::sum);
            figures.merge("profit", paise(report.getProfit()), Long::sum);
            figures.merge("brokerage", paise(report.getBrokerage()), Long::sum);
            figures.merge("misc charges", paise(report.getMiscCharges()), Long::sum);
        }

        private static long paise(double rupees) {
            return Math.round(rupees * 100);
        }

        boolean isNil() {
            return figures.values().stream().allMatch(amount -> amount == 0L);
        }

        Totals plus(Totals other) {
            Map<String, Long> sum = new TreeMap<>(figures);
            other.figures.forEach((figure, amount) -> sum.merge(figure, amount, Long::sum));
            return new Totals(sum);
        }
    }
}
