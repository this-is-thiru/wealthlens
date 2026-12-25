package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.trade.dto.SaleValuations.Observation;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.math.BigDecimal;
import java.math.MathContext;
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

/** Puts dated per-unit observations on the same unit basis as a recorded sale row. */
public final class SaleValuationBasis {

    private static final Comparator<ObservationKey> KEY_ORDER = Comparator.comparing(ObservationKey::valuedOn)
            .thenComparing(key -> key.exchange().orElse(""))
            .thenComparing(key -> key.quotedOn().orElse(LocalDate.MIN));

    private SaleValuationBasis() {
    }

    public static boolean carriesValuations(TradeOutcomeEntity row) {
        return row.getAssetType() == AssetType.EQUITY || row.getAssetType() == AssetType.MUTUAL_FUND;
    }

    public static SaleValuations of(List<TradeOutcomeEntity> rows, Map<String, List<InstrumentValuation>> observations) {
        List<String> stockCodes = rows.stream().map(TradeOutcomeEntity::getStockCode)
                .filter(Objects::nonNull).distinct().sorted().toList();
        Map<ObservationKey, BigDecimal> values = new TreeMap<>(KEY_ORDER);
        Map<LocalDate, String> unavailable = new TreeMap<>();
        Set<LocalDate> notListed = new TreeSet<>();
        for (TradeOutcomeEntity row : rows) {
            addValues(row, observationsFor(row, observations), values, unavailable, notListed);
        }
        values.keySet().removeIf(key -> unavailable.containsKey(key.valuedOn()));
        notListed.removeAll(unavailable.keySet());
        List<Observation> published = values.entrySet().stream()
                .map(entry -> new Observation(entry.getKey().valuedOn(), entry.getValue(),
                        entry.getKey().exchange(), entry.getKey().quotedOn()))
                .toList();
        return new SaleValuations(stockCodes, published, unavailable, List.copyOf(notListed));
    }

    private static void addValues(TradeOutcomeEntity row, List<InstrumentValuation> observations,
                                  Map<ObservationKey, BigDecimal> values,
                                  Map<LocalDate, String> unavailable, Set<LocalDate> notListed) {
        Map<LocalDate, List<InstrumentValuation>> byDate = observations.stream()
                .collect(Collectors.groupingBy(InstrumentValuation::valuedOn, TreeMap::new, Collectors.toList()));
        for (Map.Entry<LocalDate, List<InstrumentValuation>> entry : byDate.entrySet()) {
            LocalDate date = entry.getKey();
            List<InstrumentValuation> handRows = entry.getValue().stream()
                    .filter(obs -> obs.exchange().isEmpty()).toList();
            List<InstrumentValuation> selected = handRows.isEmpty() ? entry.getValue() : handRows;
            for (InstrumentValuation observation : selected) {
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
                    ObservationKey key = new ObservationKey(date, observation.exchange(), observation.quotedOn());
                    values.merge(key, valueOf(row, observation.valuePerUnitRupees(), later), BigDecimal::add);
                }
            }
        }
    }

    public static List<InstrumentValuation> observationsFor(TradeOutcomeEntity row, Map<String, List<InstrumentValuation>> observations) {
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

    private record ObservationKey(LocalDate valuedOn, Optional<String> exchange, Optional<LocalDate> quotedOn) {
    }
}
