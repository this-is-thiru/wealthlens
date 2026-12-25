package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult.LotFigure;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a correction does to the shares held and to the realised gain of each year (W-717). An intraday trade never reached the
 * holding, so correcting one changes neither.
 *
 * @param holdings the traded stock at its broker, and any a demerger or conversion made from it, that has shares before or after
 * @param years the financial years with a sale before or after
 */
public record CorrectionEffect(List<HeldQuantity> holdings, List<YearGain> years) {

    public record HeldQuantity(String stockCode, BrokerName brokerName, double quantityBefore, double quantityAfter) {
    }

    /** A year with no sale on one side has a gain of nil there. */
    public record YearGain(String financialYear, double realisedGainBefore, double realisedGainAfter) {
    }

    private record Held(String stockCode, BrokerName brokerName) {
    }

    public static CorrectionEffect of(HoldingRebuildResult rebuilt) {
        Map<Held, Double> before = quantities(rebuilt.before().lots());
        Map<Held, Double> after = quantities(rebuilt.after().lots());
        List<HeldQuantity> holdings = Stream.concat(before.keySet().stream(), after.keySet().stream()).distinct()
                .sorted(Comparator.comparing(Held::stockCode).thenComparing(Held::brokerName))
                .map(held -> new HeldQuantity(held.stockCode(), held.brokerName(), before.getOrDefault(held, 0.0),
                        after.getOrDefault(held, 0.0))).toList();
        Map<String, Double> gainsBefore = rebuilt.before().realisedGainByYear();
        Map<String, Double> gainsAfter = rebuilt.after().realisedGainByYear();
        TreeSet<String> years = new TreeSet<>(gainsBefore.keySet());
        years.addAll(gainsAfter.keySet());
        return new CorrectionEffect(holdings, years.stream().map(year -> new YearGain(year, gainsBefore.getOrDefault(year, 0.0),
                gainsAfter.getOrDefault(year, 0.0))).toList());
    }

    private static Map<Held, Double> quantities(List<LotFigure> lots) {
        return lots.stream().collect(Collectors.groupingBy(lot -> new Held(lot.stockCode(), lot.brokerName()),
                Collectors.summingDouble(LotFigure::quantity)));
    }
}
