package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;

/**
 * Preview or confirmation of opening positions created from a broker's holdings statement (W-591, D-1434).
 *
 * @param confirmed whether the openings and import start were written ({@code false} = preview only)
 * @param importStartsOn the broker import start date in force or to be set (the day after {@code statementDate})
 */
public record HoldingsOpeningResponse(
        BrokerName brokerName,
        String accountHolder,
        LocalDate statementDate,
        LocalDate acquiredOnOrBefore,
        boolean confirmed,
        LocalDate importStartsOn,
        List<OpeningLine> openings,
        List<SkippedLine> skipped) {

    public HoldingsOpeningResponse {
        openings = List.copyOf(openings);
        skipped = List.copyOf(skipped);
    }

    /** One opening position that will be (preview) or was (confirmed) created from a statement row. */
    public record OpeningLine(
            int row,
            String stockCode,
            String stockName,
            String isin,
            double quantity,
            Double totalCost,
            boolean costUnknown,
            CostEvidence costEvidence,
            AcquisitionDateBound acquisitionDateBound,
            LocalDate acquisitionDate,
            String movementId) {
    }

    /** One statement row that cannot open a position, with the reason it was skipped. */
    public record SkippedLine(
            int row,
            String name,
            String isin,
            String stockCode,
            String reason,
            SkipReason reasonCode) {
    }

    /** Why a statement row opens no position, for a page to say in its own words (W-826). */
    public enum SkipReason {
        STOCK_NOT_ON_FILE,
        /** A trade, movement or transfer of the holding is recorded by the statement's day. */
        ALREADY_RECORDED,
        /** The statement does not say whether it is a share or a fund. */
        KIND_NOT_STATED,
        /** The statement has no average price, and opening without a cost was not asked for. */
        COST_NOT_STATED
    }
}
