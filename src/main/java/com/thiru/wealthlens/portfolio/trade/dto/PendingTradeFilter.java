package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.util.StringUtils;

/**
 * What a caller narrows the waiting trades, and their counts by reason, to (W-912). Each part is optional and an empty one is as if left out;
 * a trade kept matches every part given.
 *
 * @param search each of its words is in the stock's code or name, the broker, buy or sell, or the day, whatever its case
 * @param from the first trade date kept, given together with {@code to}
 */
public record PendingTradeFilter(String search, BrokerName brokerName, String accountHolderId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

    public PendingTradeFilter {
        search = StringUtils.hasText(search) ? search : null;
        accountHolderId = StringUtils.hasText(accountHolderId) ? accountHolderId : null;
    }

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    public Optional<DatePeriod> period() {
        return DatePeriod.of(from, to);
    }
}
