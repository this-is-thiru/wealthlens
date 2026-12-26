package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * What a caller narrows the holding entries to, on screen and in the workbook alike (W-713). Each part is optional; an entry matches when it
 * matches every part given.
 *
 * @param brokerName a transfer matches by either of its brokers
 */
public record HoldingEntryFilter(String stockCode, BrokerName brokerName, String accountHolderId, HoldingEntryKind kind,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, InstrumentKind instrumentKind) {

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    public Predicate<HoldingEntry> matchingEntryFields() {
        Optional<DatePeriod> period = DatePeriod.of(from, to);
        return entry -> (stockCode == null || stockCode.equals(entry.stockCode()))
                && (kind == null || kind == entry.kind())
                && period.map(days -> days.contains(entry.date())).orElse(true)
                && isInAccount(entry);
    }

    private boolean isInAccount(HoldingEntry entry) {
        return isHolder(entry.accountHolderId()) && switch (entry) {
            case HoldingEntry.Trade(var row, _) -> isBroker(row.getBrokerName());
            case HoldingEntry.Movement(var row) -> isBroker(row.getBrokerName());
            case HoldingEntry.Transfer(var row) -> isBroker(row.getFromBroker()) || isBroker(row.getToBroker());
        };
    }

    private boolean isHolder(String holderId) {
        return accountHolderId == null || accountHolderId.equals(holderId);
    }

    private boolean isBroker(BrokerName broker) {
        return brokerName == null || brokerName == broker;
    }
}
