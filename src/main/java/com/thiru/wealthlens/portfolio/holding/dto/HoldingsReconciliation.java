package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationCause;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A broker's holdings statement set beside the app's open lots for that broker and holder (W-355a, D-1181). Read-only: nothing of
 * the file is kept.
 *
 * <p>The app may be months behind the broker (owner, 2026-12-03), so the answer publishes the dates that tell which period it lacks
 * rather than deciding that a gap explains a difference: {@code recordedThrough} before {@code statementDate} means the trades
 * between them are not in the app; {@code tradeDatesAfterStatement} lists, one entry per trade, what the app already holds dated
 * after the statement (C7a), which its open lots include.
 *
 * @param recordedThrough the date of the latest trade the app holds for this broker and holder; empty when it holds none
 */
public record HoldingsReconciliation(BrokerName brokerName, String accountHolder, LocalDate statementDate,
        Optional<LocalDate> recordedThrough, List<LocalDate> tradeDatesAfterStatement, List<Line> lines) {

    public HoldingsReconciliation {
        tradeDatesAfterStatement = List.copyOf(tradeDatesAfterStatement);
        lines = List.copyOf(lines);
    }

    /**
     * One instrument on either side.
     *
     * @param stockCode   the app's code for it; empty when the statement's ISIN is not registered
     * @param broker      what the statement says; empty when it lists the instrument nowhere
     * @param app         the app's open lots; empty when the instrument could not be resolved
     * @param quantityGap the statement's quantity less the app's, at the statement's scale; empty when unresolved
     * @param isinNotice  present when the statement's ISIN is not the registry's ISIN in force on {@code statementDate} (W-523, C3a)
     */
    public record Line(Optional<String> stockCode, Optional<BrokerHolding> broker, Optional<AppSide> app, Optional<Double> quantityGap,
            ReconciliationStatus status, Optional<String> isinNotice, List<ReconciliationCause> likelyCauses) {

        public Line {
            likelyCauses = List.copyOf(likelyCauses);
        }
    }

    /**
     * @param replayedQuantity what the holding's replay makes open; empty when the key could not be replayed
     * @param averagePrice the open lots' price weighted by quantity; empty when none is open
     * @param lastTrade    the latest trade the app holds in this instrument for this broker and holder
     */
    public record AppSide(double openQuantity, Optional<Double> replayedQuantity, Optional<Double> averagePrice,
            Optional<LocalDate> lastTrade) {
    }
}
