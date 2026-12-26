package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeHistoryFilter;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's charge rows within the history's filters: those whose stock, trade id, broker or rate card contains a text, whatever its
 * case (W-660), one account holder's (W-743), and those the engine could not fully price (W-664). Matched by the database, so a page
 * of matches is a full page.
 */
record ChargeHistorySearch(String email, ChargeHistoryFilter filter) {

    Specification<UserChargeEntity> matching() {
        List<QueryFilter> filters = new ArrayList<>();
        DatePeriod.of(filter.from(), filter.to()).ifPresent(days -> {
            filters.add(filter("transaction_date", FilterOperation.GREATER_THAN_OR_EQUAL_TO, days.from()));
            filters.add(filter("transaction_date", FilterOperation.LESSER_THAN_OR_EQUAL_TO, days.to()));
        });
        Optional.ofNullable(filter.assetType()).ifPresent(type -> filters.add(filter("asset_type", FilterOperation.EQUALS, type.name())));
        Optional.ofNullable(filter.accountHolderId()).ifPresent(holder ->
                filters.add(filter("account_holder_id", FilterOperation.EQUALS, holder)));
        Optional.ofNullable(filter.search()).ifPresent(wanted -> filters.add(QueryFilter.builder()
                .anyOf(Stream.of("stock_code", "transaction_id", "schedule_code", "broker_name")
                        .map(key -> filter(key, FilterOperation.CONTAINS_TEXT, wanted)).toList()).build()));
        if (filter.gapsOnly()) {
            filters.add(QueryFilter.builder().filterKey("resolution").operation(FilterOperation.CONTAINS)
                    .values(List.copyOf(ChargeResolution.UNRESOLVED)).build());
        }
        Specification<UserChargeEntity> history = QueryBuilder.build(UserMail.from(email), UserChargeEntity.SEARCHABLE_FIELDS, filters);
        if (filter.instrumentKind() == null) {
            return history;
        }
        return history.and((charge, query, criteria) -> {
            var codes = query.subquery(String.class);
            var instrument = codes.from(InstrumentEntity.class);
            codes.select(instrument.get("stockCode")).where(criteria.equal(instrument.get("kind"), filter.instrumentKind()));
            return charge.get("stockCode").in(codes);
        });
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
