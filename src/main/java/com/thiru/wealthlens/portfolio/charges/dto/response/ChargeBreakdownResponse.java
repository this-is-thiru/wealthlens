package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * A contract note as the API returns it — the same shape whether the charge was simulated or is
 * being read back from a user's history.
 *
 * <p>A deliberate translation rather than the engine's own record. {@code ChargeComputation} is an
 * internal type whose fields move as the engine does, and a published API should not move with it.
 * It also carries {@code scheduleId}, the card's row id, of no use to a caller; the
 * {@code scheduleCode} beside it is the thing a human can look up.
 *
 * <p>{@code resolution} is always populated, including when nothing was charged. A zero total with
 * {@code NO_SCHEDULE} is a gap in the rate cards; a zero total with {@code CORPORATE_ACTION_EXEMPT}
 * is correct. Returning an empty list without saying which would leave the caller to guess.
 */
@Data
@NoArgsConstructor
@ToString
public class ChargeBreakdownResponse {

    private String scheduleCode;

    /** The statutory card that priced the law's lines, where one did (D-380). */
    private String statutoryScheduleCode;

    private String instrumentId;

    private ChargeResolution resolution;

    private List<ChargeLine> lines;

    /** Denormalised from {@code lines}, in evaluation order, so a breakdown reads naturally. */
    private Map<String, Double> amountByCode;

    private double totalCharges;

    /** What the user typed as the trade's charge (W-770); empty where none was typed, which is stored as nil, and on a simulated trade. */
    private Optional<Double> enteredCharges = Optional.empty();

    public static ChargeBreakdownResponse from(ChargeComputation computation) {
        ChargeBreakdownResponse response = new ChargeBreakdownResponse();
        response.scheduleCode = computation.scheduleCode();
        response.statutoryScheduleCode = computation.statutoryScheduleCode();
        response.instrumentId = computation.instrumentId();
        response.resolution = computation.resolution();
        response.lines = computation.lines();
        response.amountByCode = computation.amountByCode();
        response.totalCharges = computation.total();
        return response;
    }

    public static ChargeBreakdownResponse from(UserChargeEntity charge, Optional<Double> enteredCharges) {
        ChargeBreakdownResponse response = new ChargeBreakdownResponse();
        response.scheduleCode = charge.getScheduleCode();
        response.statutoryScheduleCode = charge.getStatutoryScheduleCode();
        response.instrumentId = charge.getInstrumentId();
        response.resolution = charge.getResolution();
        response.lines = charge.getLines();
        response.amountByCode = orderedAmountByCode(charge);
        response.totalCharges = charge.getTotalCharges();
        response.enteredCharges = enteredCharges;
        return response;
    }

    /** Preserves {@code lines} evaluation order in {@code amountByCode} (relational map rows have no inherent order). */
    private static Map<String, Double> orderedAmountByCode(UserChargeEntity charge) {
        Map<String, Double> stored = charge.getAmountByCode();
        if (stored == null || stored.isEmpty()) {
            return stored;
        }
        Map<String, Double> ordered = new LinkedHashMap<>();
        if (charge.getLines() != null) {
            for (ChargeLine line : charge.getLines()) {
                if (stored.containsKey(line.getCode())) {
                    ordered.putIfAbsent(line.getCode(), stored.get(line.getCode()));
                }
            }
        }
        stored.forEach(ordered::putIfAbsent);
        return ordered;
    }
}
