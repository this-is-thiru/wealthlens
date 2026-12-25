package com.thiru.wealthlens.portfolio.charges.dto.context;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What one event cost, line by line, together with why those lines and no others.
 *
 * <p>An empty result is never silent: {@code resolution} distinguishes a corporate action that was
 * deliberately exempt from a period with no rate card on file.
 *
 * <p>{@code statutoryScheduleId} / {@code statutoryScheduleCode} name the statutory card that
 * contributed lines, where one resolved (D-380).
 */
public record ChargeComputation(
        String scheduleId,
        String scheduleCode,
        String statutoryScheduleId,
        String statutoryScheduleCode,
        String instrumentId,
        ChargeResolution resolution,
        List<ChargeLine> lines,
        double total) {

    public static ChargeComputation empty(ChargeResolution resolution) {
        return new ChargeComputation(null, null, null, null, null, resolution, List.of(), 0.0);
    }

    /**
     * Whether this names a figure at all. Nil from a resolution the engine does not stand behind means it could not price the
     * trade, which says nothing about what the trade cost; a nil it does stand behind, or any figure, is an answer. The stored
     * row reads the same rule as {@code UserChargeEntity.hasFigure} (W-478): change both together.
     */
    public boolean hasFigure() {
        return total != 0 || !resolution.isUnresolved();
    }

    /** The amount charged under a code, or zero if it was not charged. */
    public double amountOf(String code) {
        return lines.stream()
                .filter(line -> line.getCode().equals(code))
                .mapToDouble(ChargeLine::getAmount)
                .sum();
    }

    /** Denormalised for aggregation. Preserves evaluation order so a breakdown reads naturally. */
    public Map<String, Double> amountByCode() {
        return lines.stream().collect(Collectors.toMap(
                ChargeLine::getCode,
                ChargeLine::getAmount,
                Double::sum,
                LinkedHashMap::new));
    }

    /** Whether anything was actually charged. */
    public boolean isEmpty() {
        return lines.isEmpty();
    }
}
