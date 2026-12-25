package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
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
 * case (W-660), and those the engine could not fully price (W-664). Matched by the database, so a page of matches is a full page.
 */
record ChargeHistorySearch(String email, Optional<DatePeriod> period, Optional<AssetType> assetType, Optional<String> text,
        boolean gapsOnly) {

    Specification<UserChargeEntity> matching() {
        List<QueryFilter> filters = new ArrayList<>();
        period.ifPresent(days -> {
            filters.add(filter("transaction_date", FilterOperation.GREATER_THAN_OR_EQUAL_TO, days.from()));
            filters.add(filter("transaction_date", FilterOperation.LESSER_THAN_OR_EQUAL_TO, days.to()));
        });
        assetType.ifPresent(type -> filters.add(filter("asset_type", FilterOperation.EQUALS, type.name())));
        text.ifPresent(wanted -> filters.add(QueryFilter.builder()
                .anyOf(Stream.of("stock_code", "transaction_id", "schedule_code", "broker_name")
                        .map(key -> filter(key, FilterOperation.CONTAINS_TEXT, wanted)).toList()).build()));
        if (gapsOnly) {
            filters.add(QueryFilter.builder().filterKey("resolution").operation(FilterOperation.CONTAINS)
                    .values(List.copyOf(ChargeResolution.UNRESOLVED)).build());
        }
        return QueryBuilder.build(UserMail.from(email), UserChargeEntity.SEARCHABLE_FIELDS, filters);
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
