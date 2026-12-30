package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * What a caller narrows the holding entries to, on screen and in the workbook alike (W-713). Each part is optional; an entry matches when it
 * matches every part given.
 *
 * @param brokerName a transfer matches by either of its brokers
 * @param search each of its words is in the stock's code or name, whatever its case; a blank one is none (W-832)
 * @param side trades bought or sold; what is no trade has neither side
 * @param fromCorporateAction true for the trades a corporate action made, false for every other entry
 */
public record HoldingEntryFilter(String stockCode, BrokerName brokerName, String accountHolderId, HoldingEntryKind kind,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, InstrumentKind instrumentKind,
        String search, TransactionType side, Boolean fromCorporateAction) {

    private static final HoldingEntryFilter EVERYTHING = of(null, null, null, null, null);

    public static HoldingEntryFilter everything() {
        return EVERYTHING;
    }

    /** One holder's entries, or every holder's. */
    public static HoldingEntryFilter ofHolder(Optional<String> accountHolderId) {
        return of(null, accountHolderId.orElse(null), null, null, null);
    }

    /** One holder's entries at one broker. */
    public static HoldingEntryFilter ofAccount(BrokerName brokerName, String accountHolderId) {
        return of(brokerName, accountHolderId, null, null, null);
    }

    /** The trades of one holder, or of all, in the period or on any day. */
    public static HoldingEntryFilter tradesOf(Optional<String> accountHolderId, Optional<DatePeriod> period) {
        return of(null, accountHolderId.orElse(null), HoldingEntryKind.TRADE, period.map(DatePeriod::from).orElse(null),
                period.map(DatePeriod::to).orElse(null));
    }

    private static HoldingEntryFilter of(BrokerName brokerName, String accountHolderId, HoldingEntryKind kind, LocalDate from, LocalDate to) {
        return new HoldingEntryFilter(null, brokerName, accountHolderId, kind, from, to, null, null, null, null);
    }
}
