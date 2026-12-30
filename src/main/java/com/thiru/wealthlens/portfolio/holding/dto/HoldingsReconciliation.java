package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationCause;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationStatus;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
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
     * @param isinMismatch the notice's facts (W-924); present when it is
     * @param stockName   the stock's name on file (W-924); empty when unresolved, or it has none
     * @param instrumentKind what the stock is, as on file now (W-924); empty when unresolved, or its kind is not on file
     */
    public record Line(Optional<String> stockCode, Optional<BrokerHolding> broker, Optional<AppSide> app, Optional<Double> quantityGap,
            ReconciliationStatus status, Optional<String> isinNotice, List<ReconciliationCause> likelyCauses,
            Optional<IsinMismatch> isinMismatch, Optional<String> stockName, Optional<InstrumentKind> instrumentKind) {

        public Line {
            likelyCauses = List.copyOf(likelyCauses);
        }

        /** The same line with the name and kind on file for its stock. */
        public Line labelled(Optional<InstrumentLabel> label) {
            return new Line(stockCode, broker, app, quantityGap, status, isinNotice, likelyCauses, isinMismatch,
                    label.map(InstrumentLabel::name), label.map(InstrumentLabel::kind));
        }
    }

    /** @param isinInForce the registry's ISIN for the stock on the statement's day; empty when none was in force then */
    public record IsinMismatch(String statementIsin, Optional<String> isinInForce) {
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
