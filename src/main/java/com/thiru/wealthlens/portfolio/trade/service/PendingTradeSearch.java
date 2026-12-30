package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeFilter;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's waiting trades within a filter (W-912), read alike by the list and by its counts, so the two agree.
 *
 * @param reasons the reasons to keep; empty keeps every one
 */
record PendingTradeSearch(UserMail userMail, List<PendingTradeStatus> statuses, List<PendingReasonCode> reasons, PendingTradeFilter filter) {

    Specification<PendingTradeEntity> matching() {
        List<QueryFilter> filters = new ArrayList<>(List.of(oneOf("status", statuses)));
        if (!reasons.isEmpty()) {
            filters.add(oneOf("reason_code", reasons));
        }
        Optional.ofNullable(filter.brokerName()).ifPresent(broker -> filters.add(filter("broker_name", FilterOperation.EQUALS, broker.name())));
        Optional.ofNullable(filter.accountHolderId()).ifPresent(holder -> filters.add(filter("account_holder_id", FilterOperation.EQUALS, holder)));
        filter.period().ifPresent(days -> {
            filters.add(filter("transaction_date", FilterOperation.GREATER_THAN_OR_EQUAL_TO, days.from()));
            filters.add(filter("transaction_date", FilterOperation.LESSER_THAN_OR_EQUAL_TO, days.to()));
        });
        Specification<PendingTradeEntity> narrowed = QueryBuilder.build(userMail, PendingTradeEntity.SEARCHABLE_FIELDS, filters);
        return Optional.ofNullable(filter.search())
                .map(typed -> narrowed.and(new TradeSearch<PendingTradeEntity>(userMail, PendingTradeEntity.SEARCHABLE_FIELDS, typed).matching()))
                .orElse(narrowed);
    }

    private static QueryFilter oneOf(String filterKey, List<? extends Enum<?>> values) {
        return QueryFilter.builder().filterKey(filterKey).operation(FilterOperation.CONTAINS)
                .values(values.stream().<Object>map(Enum::name).toList()).build();
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
