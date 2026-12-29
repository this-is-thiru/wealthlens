package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * What a caller narrows the corporate actions on shares they held to (W-758). Each part is optional; an action matches when it matches
 * every part given.
 *
 * @param applied true for those applied already, false for those still to apply
 * @param search each of its words is in the code or name of the stock, or of the stock it became, whatever its case (W-888)
 * @param from the first record date kept, given together with {@code to}
 */
public record HeldCorporateActionFilter(Boolean applied, String stockCode, BrokerName brokerName, String accountHolderId,
        String search, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    public Predicate<CorporateActionEntity> matchingAction() {
        Optional<DatePeriod> period = DatePeriod.of(from, to);
        return action -> (stockCode == null || stockCode.equals(action.getStockCode()))
                && period.map(days -> days.contains(action.getRecordDate())).orElse(true)
                && holdsSearch(action);
    }

    /** @param holderIds whose shares the action fell on at the broker */
    public boolean matchesHolding(BrokerName broker, Set<String> holderIds, boolean isApplied) {
        return (applied == null || applied == isApplied)
                && (brokerName == null || brokerName == broker)
                && (accountHolderId == null || holderIds.contains(accountHolderId));
    }

    private boolean holdsSearch(CorporateActionEntity action) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String names = Stream.of(action.getStockCode(), action.getStockName(), action.getToStockCode(), action.getToStockName())
                .filter(Objects::nonNull).collect(Collectors.joining("\n")).toLowerCase(Locale.ROOT);
        return WHITESPACE.splitAsStream(search.strip().toLowerCase(Locale.ROOT)).allMatch(names::contains);
    }
}
