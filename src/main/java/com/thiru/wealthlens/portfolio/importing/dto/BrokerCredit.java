package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import java.time.LocalDate;

/**
 * One credit movement a broker's export writes, every cell already checked (W-540l2, W-540q8): a Zerodha IPO row names its symbol,
 * an Upstox allotment its scrip code, neither an ISIN; the statement's own date is not the depository's credit date (the caller
 * states that).
 */
public record BrokerCredit(int row, String symbol, InstrumentAliasKind instrumentKind, String instrument,
        LocalDate statementDate, double quantity, double unitPrice, MovementReasonCode reasonCode, AssetType assetType) {
}
