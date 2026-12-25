package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Compares a replayed holding with the stored one, fact by fact (W-540d1a). An open lot is matched by its first buy transaction;
 * a sale's rows by the sale's transaction, then in order of buy date, quantity, price and gain, since a stored row names a lot
 * that was deleted once sold out. Amounts compare within {@code DoubleUtil}'s tolerance, never exactly.
 */
public final class HoldingComparison {

    private static final String ABSENT = "absent";
    private static final String NO_SALE = "none";

    private static final Comparator<Map<String, Object>> ROW_ORDER = Comparator
            .comparing((Map<String, Object> row) -> (LocalDate) row.get("buyDate"), Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(row -> amount(row.get("buyQuantity")))
            .thenComparing(row -> amount(row.get("originalBuyPrice")))
            .thenComparing(row -> amount(row.get("netProfit")));

    private HoldingComparison() {
    }

    /** The holding's differences, lots first, each list in a fixed order. */
    public static List<HoldingDifference> compare(HoldingKey key, ReplayedHolding replayed, List<AssetEntity> storedLots,
                                                  List<TradeOutcomeEntity> storedRows, boolean hasV1OrFlowlessTrade) {
        Recorder recorder = new Recorder(key, hasV1OrFlowlessTrade);
        compareLots(recorder, replayed, storedLots);
        compareSales(recorder, replayed, storedRows);
        return recorder.differences;
    }

    private static void compareLots(Recorder recorder, ReplayedHolding replayed, List<AssetEntity> storedLots) {
        Map<String, Map<String, Object>> stored = storedLots.stream()
                .collect(Collectors.toMap(HoldingComparison::firstBuy, HoldingComparison::lotFacts, (first, second) -> first));
        Map<String, Map<String, Object>> replayedLots = replayed.lots().stream()
                .filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                .collect(Collectors.toMap(AssetEntity::getId, HoldingComparison::lotFacts));
        for (String id : new TreeSet<>(union(stored.keySet(), replayedLots.keySet()))) {
            recorder.compare(HoldingDifferenceKind.LOT, id, "lot", stored.get(id), replayedLots.get(id));
        }
    }

    private static void compareSales(Recorder recorder, ReplayedHolding replayed, List<TradeOutcomeEntity> storedRows) {
        Map<String, List<Map<String, Object>>> stored = storedRows.stream().collect(Collectors.groupingBy(
                HoldingComparison::saleOf,
                Collectors.mapping(HoldingComparison::rowFacts, Collectors.toList())));
        Map<String, List<Map<String, Object>>> replayedRows = replayed.rowsBySale().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        sale -> sale.getValue().stream().map(HoldingComparison::rowFacts).toList()));
        TreeSet<String> sales = new TreeSet<>(union(stored.keySet(), replayedRows.keySet()));
        sales.addAll(replayed.refusedSales().keySet());
        for (String sale : sales) {
            List<Map<String, Object>> storedSale = sorted(stored.getOrDefault(sale, List.of()));
            if (replayed.refusedSales().containsKey(sale)) {
                recorder.add(HoldingDifferenceKind.OUTCOME, sale, "sale", storedSale.size() + " rows",
                        "refused: " + replayed.refusedSales().get(sale));
                continue;
            }
            List<Map<String, Object>> replayedSale = sorted(replayedRows.getOrDefault(sale, List.of()));
            if (storedSale.size() != replayedSale.size()) {
                recorder.add(HoldingDifferenceKind.OUTCOME, sale, "rows", String.valueOf(storedSale.size()),
                        String.valueOf(replayedSale.size()));
                continue;
            }
            for (int i = 0; i < storedSale.size(); i++) {
                recorder.compare(HoldingDifferenceKind.OUTCOME, sale, "row", storedSale.get(i), replayedSale.get(i));
            }
        }
    }

    /** The sale a stored row is compared under, the id its differences carry. */
    static String saleOf(TradeOutcomeEntity row) {
        return Objects.requireNonNullElse(row.getSourceSellTransactionId(), NO_SALE);
    }

    private static String firstBuy(AssetEntity lot) {
        return lot.getBuyTransactionIds() == null || lot.getBuyTransactionIds().isEmpty() ? lot.getId()
                : lot.getBuyTransactionIds().getFirst();
    }

    private static Map<String, Object> lotFacts(AssetEntity lot) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("transactionDate", lot.getTransactionDate());
        facts.put("availableFrom", lot.getAvailableFrom());
        facts.put("segment", lot.getSegment());
        facts.put("quantity", lot.getQuantity());
        facts.put("price", lot.getPrice());
        facts.put("brokerCharges", lot.getBrokerCharges());
        facts.put("miscCharges", lot.getMiscCharges());
        facts.put("allocatedBuyCharges", lot.getAllocatedBuyCharges());
        facts.put("allocatedBuyMiscCharges", lot.getAllocatedBuyMiscCharges());
        facts.put("costEvidence", Objects.requireNonNullElse(lot.getCostEvidence(), CostEvidence.COMPLETE));
        facts.put("acquisitionDateBound", Objects.requireNonNullElse(lot.getAcquisitionDateBound(), AcquisitionDateBound.EXACT));
        return facts;
    }

    private static Map<String, Object> rowFacts(TradeOutcomeEntity row) {
        return rowFacts(TradeOutcomeContext.builder()
                .buyDate(row.getBuyDate())
                .buyQuantity(row.getBuyQuantity())
                .sellQuantity(row.getSellQuantity())
                .originalBuyPrice(row.getOriginalBuyPrice())
                .corporateActionAdjustedBuyPrice(row.getCorporateActionAdjustedBuyPrice())
                .sellPrice(row.getSellPrice())
                .sellDate(row.getSellDate())
                .buyBrokerCharges(row.getBuyBrokerCharges())
                .buyMiscCharges(row.getBuyMiscCharges())
                .sellBrokerCharges(row.getSellBrokerCharges())
                .sellMiscCharges(row.getSellMiscCharges())
                .buyChargeBreakup(row.getBuyChargeBreakup())
                .sellChargeBreakup(row.getSellChargeBreakup())
                .totalBuyValue(row.getTotalBuyValue())
                .totalSellValue(row.getTotalSellValue())
                .netProfit(row.getNetProfit())
                .holdingPeriodDays(row.getHoldingPeriodDays())
                .financialYear(row.getFinancialYear())
                .disposalCorporateAction(row.getDisposalCorporateAction())
                .costEvidence(Objects.requireNonNullElse(row.getCostEvidence(), CostEvidence.COMPLETE))
                .acquisitionDateBound(Objects.requireNonNullElse(row.getAcquisitionDateBound(), AcquisitionDateBound.EXACT))
                .build());
    }

    private static Map<String, Object> rowFacts(TradeOutcomeContext row) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("buyDate", row.getBuyDate());
        facts.put("buyQuantity", row.getBuyQuantity());
        facts.put("sellQuantity", row.getSellQuantity());
        facts.put("originalBuyPrice", row.getOriginalBuyPrice());
        facts.put("corporateActionAdjustedBuyPrice", row.getCorporateActionAdjustedBuyPrice());
        facts.put("sellPrice", row.getSellPrice());
        facts.put("sellDate", row.getSellDate());
        facts.put("buyBrokerCharges", row.getBuyBrokerCharges());
        facts.put("buyMiscCharges", row.getBuyMiscCharges());
        facts.put("sellBrokerCharges", row.getSellBrokerCharges());
        facts.put("sellMiscCharges", row.getSellMiscCharges());
        facts.put("buyChargeBreakup", row.getBuyChargeBreakup());
        facts.put("sellChargeBreakup", row.getSellChargeBreakup());
        facts.put("totalBuyValue", row.getTotalBuyValue());
        facts.put("totalSellValue", row.getTotalSellValue());
        facts.put("netProfit", row.getNetProfit());
        facts.put("holdingPeriodDays", row.getHoldingPeriodDays());
        facts.put("financialYear", row.getFinancialYear());
        facts.put("disposalCorporateAction", row.getDisposalCorporateAction());
        facts.put("costEvidence", Objects.requireNonNullElse(row.getCostEvidence(), CostEvidence.COMPLETE));
        facts.put("acquisitionDateBound", Objects.requireNonNullElse(row.getAcquisitionDateBound(), AcquisitionDateBound.EXACT));
        return facts;
    }

    private static List<Map<String, Object>> sorted(List<Map<String, Object>> rows) {
        return rows.stream().sorted(ROW_ORDER).toList();
    }

    private static <T> List<T> union(Set<T> first, Set<T> second) {
        List<T> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    private static double amount(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    private static boolean same(Object stored, Object replayed) {
        if (stored instanceof Number storedNumber && replayed instanceof Number replayedNumber) {
            return DoubleUtil.equal(storedNumber.doubleValue(), replayedNumber.doubleValue());
        }
        if (stored instanceof Map<?, ?> || replayed instanceof Map<?, ?>) {
            return sameBreakup(breakup(stored), breakup(replayed));
        }
        return Objects.equals(stored, replayed);
    }

    private static boolean sameBreakup(Map<String, Double> stored, Map<String, Double> replayed) {
        return stored.keySet().equals(replayed.keySet())
                && stored.keySet().stream().allMatch(code -> same(stored.get(code), replayed.get(code)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Double> breakup(Object value) {
        return value == null ? Map.of() : new TreeMap<>((Map<String, Double>) value);
    }

    private static String shown(Object value) {
        if (value instanceof Map<?, ?>) {
            return breakup(value).toString();
        }
        return value == null ? ABSENT : String.valueOf(value);
    }

    /** Collects one holding's differences, each naming the holding and whether it holds a V1 or flowless trade. */
    private static final class Recorder {

        private final HoldingKey key;
        private final boolean hasV1OrFlowlessTrade;
        private final List<HoldingDifference> differences = new ArrayList<>();

        private Recorder(HoldingKey key, boolean hasV1OrFlowlessTrade) {
            this.key = key;
            this.hasV1OrFlowlessTrade = hasV1OrFlowlessTrade;
        }

        private void compare(HoldingDifferenceKind kind, String id, String whole, Map<String, Object> stored,
                             Map<String, Object> replayed) {
            if (stored == null || replayed == null) {
                add(kind, id, whole, stored == null ? ABSENT : "present", replayed == null ? ABSENT : "present");
                return;
            }
            stored.forEach((field, value) -> {
                if (!same(value, replayed.get(field))) {
                    add(kind, id, field, shown(value), shown(replayed.get(field)));
                }
            });
        }

        private void add(HoldingDifferenceKind kind, String id, String field, String stored, String replayed) {
            differences.add(new HoldingDifference(key.stockCode(), key.brokerName(), key.accountHolderId(), kind, id, field,
                    stored, replayed, hasV1OrFlowlessTrade));
        }
    }
}
