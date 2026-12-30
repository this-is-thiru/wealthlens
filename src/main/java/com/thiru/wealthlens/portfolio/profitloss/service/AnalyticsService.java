package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentGroup;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.AssetAllocationResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.CashFlow;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.MarketPriceEntry;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PerformanceMetricsResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PortfolioSummaryResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.StockPerformance;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.UnderlyingAllocation;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrCoverage;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrRequest;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.enums.NoReturnReason;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.FieldFault;
import com.thiru.wealthlens.shared.exception.RequestRefusal;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

@Log4j2
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final PortfolioRepository portfolioRepository;
    private final HoldingLedger holdingLedger;
    private final ProfitAndLossRepository profitAndLossRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final AccountHolders accountHolders;
    private final Clock clock;
    private final InstrumentService instrumentService;

    /** Every figure covers the same holders: the one named, or all of the login's (W-708, D-1690). */
    public PortfolioSummaryResponse getPortfolioSummary(UserMail userMail, Optional<String> holderId) {
        String email = userMail.getEmail();
        Optional<String> holder = accountHolders.narrowedTo(email, holderId);

        List<AssetEntity> assets = lotsOf(email, holder);
        List<HoldingEntry> entries = entriesOf(email, holder);
        List<TransactionEntity> transactions = entries.stream().filter(HoldingEntry.Trade.class::isInstance)
                .map(HoldingEntry.Trade.class::cast).map(HoldingEntry.Trade::row).toList();
        List<ProfitAndLossEntity> pnlList = holder.map(id -> profitAndLossRepository.findByEmailAndAccountHolderId(email, id))
                .orElseGet(() -> profitAndLossRepository.findAllByEmail(email));

        double totalInvested = knownCost(assets);
        List<String> unknownCostStocks = unknownCostStocks(assets);

        double totalRealizedProfit = pnlList.stream()
                .map(ProfitAndLossEntity::getRealisedProfits)
                .filter(Objects::nonNull)
                .flatMap(realised -> realised.getGainsByAssetAndSegment().values().stream())
                .flatMap(bySegment -> bySegment.values().stream())
                .mapToDouble(FinancialReport::getProfit)
                .sum();

        long totalTrades = transactions.size();
        long buyTrades = transactions.stream().filter(t -> t.getTransactionType() == TransactionType.BUY).count();
        long sellTrades = transactions.stream().filter(t -> t.getTransactionType() == TransactionType.SELL).count();
        long movementCredits = entries.stream().filter(HoldingEntry.Movement.class::isInstance).map(HoldingEntry.Movement.class::cast)
                .filter(movement -> movement.row().getDirection() == MovementDirection.CREDIT).count();
        long holdingCount = assets.stream().filter(a -> a.getQuantity() != null && a.getQuantity() > 0).count();

        return PortfolioSummaryResponse.builder()
                .totalInvested(totalInvested)
                .currentPortfolioValue(null)
                .totalRealizedProfit(totalRealizedProfit)
                .totalUnrealizedProfit(null)
                .overallReturnPercentage(null)
                .totalTrades(totalTrades)
                .buyTrades(buyTrades)
                .sellTrades(sellTrades)
                .movementCredits(movementCredits)
                .holdingCount(holdingCount)
                .unknownCostStocks(unknownCostStocks)
                .stockNames(instrumentService.namesOf(unknownCostStocks))
                .lastUpdated(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)))
                .build();
    }

    private List<AssetEntity> lotsOf(String email, Optional<String> holder) {
        return holder.map(id -> portfolioRepository.findByEmailAndAccountHolderId(email, id)).orElseGet(() -> portfolioRepository.findByEmail(email));
    }

    private List<HoldingEntry> entriesOf(String email, Optional<String> holder) {
        return holdingLedger.entriesOf(email).stream().filter(entry -> covers(holder, entry.accountHolderId())).toList();
    }

    private List<TradeOutcomeEntity> salesOf(String email, Optional<String> holder) {
        return holder.map(id -> tradeOutcomeRepository.findByEmailAndAccountHolderId(email, id)).orElseGet(() -> tradeOutcomeRepository.findByEmail(email));
    }

    private static boolean covers(Optional<String> holder, String accountHolderId) {
        return holder.map(id -> id.equals(accountHolderId)).orElse(true);
    }

    /** What is held by kind, at cost. A lot of unknown cost adds nothing to a share and is named, never counted as costing zero (W-709). */
    public List<AssetAllocationResponse> getAssetAllocation(UserMail userMail, Optional<String> holderId, boolean splitByKind) {
        String email = userMail.getEmail();
        List<AssetEntity> lots = lotsOf(email, accountHolders.narrowedTo(email, holderId));
        Map<String, InstrumentKind> kinds = splitByKind ? instrumentService.kindsOf(lots.stream()
                .map(AssetEntity::getStockCode).filter(Objects::nonNull).collect(Collectors.toSet())) : Map.of();
        Map<InstrumentGroup, List<AssetEntity>> lotsByType = lots.stream()
                .filter(lot -> lot.getAssetType() != null)
                .collect(Collectors.groupingBy(lot -> new InstrumentGroup(lot.getAssetType(),
                        lot.getStockCode() == null ? null : kinds.get(lot.getStockCode()))));
        double total = lotsByType.values().stream().mapToDouble(AnalyticsService::knownCost).sum();
        Map<String, String> names = instrumentService.namesOf(unknownCostStocks(lots));

        return lotsByType.entrySet().stream()
                .map(e -> {
                    double invested = knownCost(e.getValue());
                    List<String> unknownCostStocks = unknownCostStocks(e.getValue());
                    return new AssetAllocationResponse(e.getKey().assetType(), e.getKey().instrumentKind(), invested, null,
                            total > 0 ? (invested / total) * 100 : 0.0,
                            unknownCostStocks, namesAmong(unknownCostStocks, names));
                })
                .collect(Collectors.toList());
    }

    /** What the user's money is in, at cost, the largest first: a gold fund and a gold bond are both gold (W-785). */
    public List<UnderlyingAllocation> allocationByUnderlying(UserMail userMail, Optional<String> holderId) {
        String email = userMail.getEmail();
        List<AssetEntity> lots = lotsOf(email, accountHolders.narrowedTo(email, holderId)).stream()
                .filter(lot -> lot.getStockCode() != null).toList();
        Map<String, Underlying> underlyings = instrumentService.underlyingsOf(lots.stream().map(AssetEntity::getStockCode)
                .collect(Collectors.toSet()));
        Map<Optional<Underlying>, List<AssetEntity>> held = lots.stream()
                .collect(Collectors.groupingBy(lot -> Optional.ofNullable(underlyings.get(lot.getStockCode()))));
        double total = held.values().stream().mapToDouble(AnalyticsService::knownCost).sum();
        Map<String, String> names = instrumentService.namesOf(unknownCostStocks(lots));
        return held.entrySet().stream().map(group -> {
            double invested = knownCost(group.getValue());
            List<String> unknownCostStocks = unknownCostStocks(group.getValue());
            return new UnderlyingAllocation(group.getKey().orElse(null), invested, total > 0 ? invested / total * 100 : 0,
                    unknownCostStocks, namesAmong(unknownCostStocks, names));
        }).sorted(Comparator.comparingDouble(UnderlyingAllocation::investedRupees).reversed()).toList();
    }

    private static Map<String, String> namesAmong(List<String> stockCodes, Map<String, String> names) {
        return stockCodes.stream().filter(names::containsKey).collect(Collectors.toMap(code -> code, names::get));
    }

    private static double knownCost(List<AssetEntity> lots) {
        return lots.stream().filter(lot -> lot.getCostEvidence() != CostEvidence.UNKNOWN_COST)
                .mapToDouble(lot -> lot.getPrice() * lot.getQuantity()).sum();
    }

    private static List<String> unknownCostStocks(List<AssetEntity> lots) {
        return lots.stream().filter(lot -> lot.getQuantity() != null && lot.getQuantity() > 0)
                .filter(lot -> lot.getCostEvidence() == CostEvidence.UNKNOWN_COST)
                .map(AssetEntity::getStockCode).filter(Objects::nonNull).distinct().sorted().toList();
    }

    /** A stock is left out whole and named when what some of its sold shares cost is not known, as the trade activity does (W-709). */
    public PerformanceMetricsResponse getPerformanceMetrics(UserMail userMail, Optional<String> holderId) {
        String email = userMail.getEmail();
        // A property sale is not a market trade (W-227, D-1201): it would count as a trade, a win and a best stock
        List<TradeOutcomeEntity> sales = salesOf(email, accountHolders.narrowedTo(email, holderId)).stream()
                .filter(outcome -> outcome.getAssetType() != AssetType.LAND_OR_BUILDING).toList();
        List<String> withoutProfit = sales.stream().filter(sale -> sale.getCostEvidence() == CostEvidence.UNKNOWN_COST)
                .map(TradeOutcomeEntity::getStockCode).distinct().sorted().toList();
        List<TradeOutcomeEntity> outcomes = sales.stream().filter(sale -> !withoutProfit.contains(sale.getStockCode())).toList();
        PerformanceMetricsResponse metrics = outcomes.isEmpty() ? emptyPerformanceMetrics() : metricsOf(outcomes);
        metrics.setStocksWithoutProfit(withoutProfit);
        metrics.setStockNames(instrumentService.namesOf(withoutProfit));
        return metrics;
    }

    private static PerformanceMetricsResponse metricsOf(List<TradeOutcomeEntity> outcomes) {
        // A sale from several lots is won or lost once, on what its rows add up to (W-839)
        List<Double> profitBySale = outcomes.stream().collect(Collectors.groupingBy(TradeOutcomeEntity::saleId,
                Collectors.mapping(TradeOutcomeEntity::getNetProfit, Collectors.toList()))).values().stream().map(TMoney::sum).toList();
        List<Double> wins = profitBySale.stream().filter(profit -> profit > 0).toList();
        List<Double> losses = profitBySale.stream().filter(profit -> profit < 0).toList();
        long breakevenCount = profitBySale.stream().filter(profit -> profit == 0).count();

        double avgProfit = wins.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double avgLoss = losses.stream().mapToDouble(Math::abs).average().orElse(0.0);

        // With no losses there is no ratio; 0.0 would read as no wins (W-322)
        Double winLossRatio = !losses.isEmpty() ? (double) wins.size() / losses.size() : null;
        // By lot: the lots of one sale can be bought on different days
        double avgHolding = outcomes.stream().mapToDouble(TradeOutcomeEntity::getHoldingPeriodDays).average().orElse(0.0);

        // Portfolio turnover = total sell value / total buy value
        double totalBuyValue = outcomes.stream().mapToDouble(TradeOutcomeEntity::getTotalBuyValue).sum();
        double totalSellValue = outcomes.stream().mapToDouble(TradeOutcomeEntity::getTotalSellValue).sum();
        double turnover = totalBuyValue > 0 ? totalSellValue / totalBuyValue : 0.0;

        // Best / worst stock by aggregated net profit
        Map<String, Double> profitByStock = outcomes.stream().collect(
                Collectors.groupingBy(TradeOutcomeEntity::getStockCode, Collectors.summingDouble(TradeOutcomeEntity::getNetProfit)));
        Map<String, Double> investedByStock = outcomes.stream().collect(
                Collectors.groupingBy(TradeOutcomeEntity::getStockCode, Collectors.summingDouble(TradeOutcomeEntity::getTotalBuyValue)));

        Map<String, String> names = latestNames(outcomes);
        StockPerformance best = profitByStock.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(e -> toStockPerformance(e, investedByStock, names))
                .orElse(null);
        StockPerformance worst = profitByStock.entrySet().stream()
                .min(Map.Entry.comparingByValue())
                .map(e -> toStockPerformance(e, investedByStock, names))
                .orElse(null);

        return PerformanceMetricsResponse.builder()
                .totalTrades((long) profitBySale.size())
                .winCount((long) wins.size())
                .lossCount((long) losses.size())
                .breakevenCount(breakevenCount)
                .averageProfitPerWin(avgProfit)
                .averageLossPerLoss(avgLoss)
                .winLossRatio(winLossRatio)
                .averageHoldingPeriodDays(avgHolding)
                .portfolioTurnover(turnover)
                .bestPerformingStock(best)
                .worstPerformingStock(worst)
                .build();
    }

    private static PerformanceMetricsResponse emptyPerformanceMetrics() {
        return PerformanceMetricsResponse.builder()
                .totalTrades(0L)
                .winCount(0L)
                .lossCount(0L)
                .breakevenCount(0L)
                .averageProfitPerWin(0.0)
                .averageLossPerLoss(0.0)
                .winLossRatio(null)
                .averageHoldingPeriodDays(0.0)
                .portfolioTurnover(0.0)
                .build();
    }

    /** Each stock's name as its latest sale recorded it; a stock sold out has no holding to read a name from (W-662). */
    private static Map<String, String> latestNames(List<TradeOutcomeEntity> outcomes) {
        return outcomes.stream().filter(outcome -> outcome.getStockName() != null)
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate, Comparator.nullsFirst(Comparator.naturalOrder())))
                .collect(Collectors.toMap(TradeOutcomeEntity::getStockCode, TradeOutcomeEntity::getStockName, (_, later) -> later));
    }

    private static StockPerformance toStockPerformance(Map.Entry<String, Double> entry, Map<String, Double> investedByStock,
            Map<String, String> names) {
        double invested = investedByStock.getOrDefault(entry.getKey(), 1.0);
        double pct = invested > 0 ? (entry.getValue() / invested) * 100 : 0.0;
        return new StockPerformance(entry.getKey(), names.get(entry.getKey()), pct, entry.getValue());
    }

    /**
     * The return on the user's recorded holdings, an allotment's cost as well as a trade's (W-540q11). A holding is valued at the
     * price the caller gives; a holding with no price is left out whole, its entries as well as its value, and named, because
     * counting what it cost and not what it is worth reads as a loss of all of it (W-318). So is a stock some of whose shares came
     * or went for a sum that was never recorded. Held trades are not recorded yet, so they are not cash flows (W-319).
     */
    public XirrResponse calculateXirr(UserMail userMail, Optional<String> holderId, XirrRequest request) {
        String email = userMail.getEmail();
        Optional<String> holder = accountHolders.narrowedTo(email, holderId);
        Map<String, Double> prices = currentPrices(request);
        List<AssetEntity> holdings = lotsOf(email, holder).stream()
                .filter(asset -> asset.getQuantity() != null && asset.getQuantity() > 0)
                .toList();
        Set<String> incomplete = incompleteCostStocks(holdings, salesOf(email, holder));
        List<HoldingEntry> entries = entriesOf(email, holder);
        Set<String> cashNotRecorded = entries.stream()
                .filter(entry -> entry.cash() instanceof HoldingEntry.Cash.NotRecorded)
                .map(HoldingEntry::stockCode)
                .filter(stockCode -> !incomplete.contains(stockCode))
                .collect(Collectors.toSet());
        Set<String> leftOut = new HashSet<>(incomplete);
        leftOut.addAll(cashNotRecorded);
        Set<String> unpriced = holdings.stream()
                .map(AssetEntity::getStockCode)
                .filter(stockCode -> !leftOut.contains(stockCode))
                .filter(stockCode -> !prices.containsKey(stockCode))
                .collect(Collectors.toSet());

        Set<String> included = new HashSet<>();
        Set<String> noCashFlow = new HashSet<>();
        List<CashFlow> cashFlows = new ArrayList<>();
        for (HoldingEntry entry : entries) {
            if (unpriced.contains(entry.stockCode()) || leftOut.contains(entry.stockCode())) {
                continue;
            }
            switch (entry.cash()) {
                case HoldingEntry.Cash.Flow(double amount) -> {
                    cashFlows.add(new CashFlow(amount, entry.date()));
                    included.add(entry.stockCode());
                }
                case HoldingEntry.Cash.None _, HoldingEntry.Cash.NotRecorded _ -> noCashFlow.add(entry.stockCode());
            }
        }
        double currentValue = holdings.stream()
                .filter(asset -> !leftOut.contains(asset.getStockCode()))
                .filter(asset -> prices.containsKey(asset.getStockCode()))
                .mapToDouble(asset -> prices.get(asset.getStockCode()) * asset.getQuantity())
                .sum();
        boolean includesOpenPositions = currentValue > 0;
        if (includesOpenPositions) {
            cashFlows.add(new CashFlow(currentValue, LocalDate.now(clock)));
        }
        String message = xirrExclusionMessage(unpriced, incomplete, cashNotRecorded);
        holdings.stream().map(AssetEntity::getStockCode).filter(prices::containsKey).filter(code -> !leftOut.contains(code))
                .forEach(included::add);
        included.remove(null);
        noCashFlow.remove(null);
        noCashFlow.removeAll(included);
        Set<String> excluded = Stream.of(leftOut, unpriced, noCashFlow).flatMap(Set::stream).filter(Objects::nonNull).collect(Collectors.toSet());
        XirrCoverage coverage = new XirrCoverage(included.size(), leftOut.size() + unpriced.size() + noCashFlow.size(),
                unpriced.stream().sorted().toList(), incomplete.stream().sorted().toList(),
                cashNotRecorded.stream().sorted().toList(), noCashFlow.stream().sorted().toList(),
                instrumentService.namesOf(excluded));
        return xirrOf(cashFlows, includesOpenPositions, message, coverage);
    }

    /** Stocks with any open lot or realised sale row not resting on complete trade history (W-586c C5). */
    private Set<String> incompleteCostStocks(List<AssetEntity> holdings, List<TradeOutcomeEntity> sales) {
        Set<String> incomplete = holdings.stream()
                .filter(asset -> asset.getCostEvidence() != null && asset.getCostEvidence() != CostEvidence.COMPLETE)
                .map(AssetEntity::getStockCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        sales.stream()
                .filter(row -> row.getCostEvidence() != null && row.getCostEvidence() != CostEvidence.COMPLETE)
                .map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull)
                .forEach(incomplete::add);
        return incomplete;
    }

    private static String xirrExclusionMessage(Set<String> unpriced, Set<String> incomplete, Set<String> cashNotRecorded) {
        List<String> parts = new ArrayList<>();
        if (!unpriced.isEmpty()) {
            parts.add("Left out for want of a current price: " + String.join(", ", unpriced.stream().sorted().toList())
                    + ". Give currentPrices for them to include them.");
        }
        if (!incomplete.isEmpty()) {
            parts.add("Left out without complete trade history: "
                    + String.join(", ", incomplete.stream().sorted().toList()) + ".");
        }
        if (!cashNotRecorded.isEmpty()) {
            parts.add("Left out because what was paid for some of the shares is not recorded: "
                    + String.join(", ", cashNotRecorded.stream().sorted().toList()) + ".");
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    /** One price per stock; a stock priced twice is refused, since either price would be a guess (W-321). */
    private static Map<String, Double> currentPrices(XirrRequest request) {
        Map<String, Double> prices = new HashMap<>();
        if (request == null || request.getCurrentPrices() == null) {
            return prices;
        }
        for (MarketPriceEntry entry : request.getCurrentPrices()) {
            if (prices.containsKey(entry.getStockCode())) {
                throw RequestRefusal.inField("Field", "currentPrices", FieldFault.Reason.NOT_VALID,
                        "names " + entry.getStockCode() + " more than once; give one price per stock");
            }
            prices.put(entry.getStockCode(), entry.getPrice());
        }
        return prices;
    }

    private XirrResponse xirrOf(List<CashFlow> cashFlows, boolean includesOpenPositions, String message, XirrCoverage coverage) {
        XirrResponse.XirrResponseBuilder response = XirrResponse.builder()
                .calculationDate(LocalDate.now(clock))
                .coverage(coverage)
                .cashFlowsCount(cashFlows.size())
                .includesOpenPositions(includesOpenPositions);
        if (cashFlows.size() < 2) {
            return noReturn(response, NoReturnReason.TOO_FEW_CASH_FLOWS, "Insufficient cash flows for XIRR calculation", message);
        }
        if (!XirrCalculator.flowsBothWays(cashFlows)) {
            return noReturn(response, NoReturnReason.ONE_WAY_CASH_FLOWS,
                    "XIRR requires at least one positive and one negative cash flow", message);
        }
        OptionalDouble xirr = XirrCalculator.calculate(cashFlows);
        if (xirr.isEmpty()) {
            return noReturn(response, NoReturnReason.NO_RATE_FOUND, "No yearly rate fits these cash flows", message);
        }
        return response.xirr(xirr.getAsDouble()).xirrPercentage(xirr.getAsDouble() * 100).converged(true).message(message).build();
    }

    /** Says why beside what was left out, since a stock left out can be the reason (W-848). */
    private static XirrResponse noReturn(XirrResponse.XirrResponseBuilder response, NoReturnReason reason, String sentence,
            String leftOut) {
        return response.xirr(0.0).xirrPercentage(0.0).converged(false).noReturnReason(reason)
                .message(leftOut == null ? sentence : sentence + ". " + leftOut).build();
    }
}
