package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import java.time.LocalDate;

/**
 * One credit movement a broker's export writes, every cell already checked (W-540l2): a Zerodha IPO row names its symbol, no
 * ISIN, and the statement's own date, which is not the depository's credit date (the caller states that).
 */
public record BrokerCredit(int row, String symbol, InstrumentAliasKind instrumentKind, String instrument,
        LocalDate statementDate, double quantity, double unitPrice, MovementReasonCode reasonCode) {
}
