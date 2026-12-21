package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Puts dated per-unit observations on the same unit basis as a recorded sale row. */
final class SaleValuationBasis {

    private SaleValuationBasis() {
    }

    static boolean carriesValuations(TradeOutcomeEntity row) {
        return row.getAssetType() == AssetType.EQUITY || row.getAssetType() == AssetType.MUTUAL_FUND;
    }

    static SaleValuations of(List<TradeOutcomeEntity> rows, Map<String, List<InstrumentValuation>> observations) {
        List<String> stockCodes = rows.stream().map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull).distinct().sorted().toList();
        Map<LocalDate, BigDecimal> values = new TreeMap<>();
        Map<LocalDate, String> unavailable = new TreeMap<>();
        Set<LocalDate> notListed = new TreeSet<>();
        for (TradeOutcomeEntity row : rows) {
            addValues(row, observationsFor(row, observations), values, unavailable, notListed);
        }
        values.keySet().removeAll(unavailable.keySet());
        notListed.removeAll(unavailable.keySet());
        return new SaleValuations(stockCodes, values, unavailable, List.copyOf(notListed));
    }

    private static void addValues(TradeOutcomeEntity row, List<InstrumentValuation> observations, Map<LocalDate, BigDecimal> values,
                                  Map<LocalDate, String> unavailable, Set<LocalDate> notListed) {
        for (InstrumentValuation observation : observations) {
            LocalDate date = observation.valuedOn();
            if (observation.basis() == Basis.NOT_LISTED) {
                notListed.add(date);
                continue;
            }
            List<CorporateActionEntity> later = row.getAppliedCorporateActions() == null ? List.of()
                    : row.getAppliedCorporateActions().stream()
                            .filter(action -> action.getExDate() != null && action.getExDate().isAfter(date))
                            .sorted(Comparator.comparing(CorporateActionEntity::getExDate)).toList();
            later.stream().filter(action -> isReshape(action.getType())).findFirst().ifPresent(action ->
                    unavailable.put(date, action.getType() + " on " + action.getExDate() + " reshaped the lot (W-601b)"));
            if (!unavailable.containsKey(date)) {
                values.merge(date, valueOf(row, observation.valuePerUnitRupees(), later), BigDecimal::add);
            }
        }
    }

    static List<InstrumentValuation> observationsFor(TradeOutcomeEntity row, Map<String, List<InstrumentValuation>> observations) {
        return carriesValuations(row) && row.getStockCode() != null ? observations.getOrDefault(row.getStockCode(), List.of()) : List.of();
    }

    private static boolean isReshape(CorporateActionType type) {
        return type == CorporateActionType.DEMERGER || CorporateActionType.CONVERSION_ACTIONS.contains(type);
    }

    private static BigDecimal valueOf(TradeOutcomeEntity row, BigDecimal perUnit, List<CorporateActionEntity> later) {
        BigDecimal originalUnitsNumerator = BigDecimal.valueOf(row.getSellQuantity());
        BigDecimal originalUnitsDenominator = BigDecimal.ONE;
        for (CorporateActionEntity action : later) {
            if (action.getType() == CorporateActionType.STOCK_SPLIT) {
                SplitRatio ratio = SplitRatio.parse(action.getRatio());
                originalUnitsNumerator = originalUnitsNumerator.multiply(BigDecimal.valueOf(ratio.oldShares()));
                originalUnitsDenominator = originalUnitsDenominator.multiply(BigDecimal.valueOf(ratio.newShares()));
            }
        }
        return perUnit.multiply(originalUnitsNumerator).divide(originalUnitsDenominator, MathContext.DECIMAL128);
    }
}
