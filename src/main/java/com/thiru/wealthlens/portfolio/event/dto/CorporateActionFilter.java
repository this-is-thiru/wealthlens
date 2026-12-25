package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * What a caller narrows the corporate actions to (W-711). Each part is optional. Matched by the database, so a page of matches is a full page.
 *
 * @param search each of its words is in the code or name of the stock, or of the stock it became, whatever its case
 * @param from the first record date kept, given together with {@code to}
 */
public record CorporateActionFilter(String search, CorporateActionType type,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    public Specification<CorporateActionEntity> matching() {
        List<QueryFilter> filters = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            WHITESPACE.splitAsStream(search.strip()).map(CorporateActionFilter::naming).forEach(filters::add);
        }
        if (type != null) {
            filters.add(filter("type", FilterOperation.EQUALS, type.name()));
        }
        DatePeriod.of(from, to).ifPresent(days -> {
            filters.add(filter("record_date", FilterOperation.GREATER_THAN_OR_EQUAL_TO, days.from()));
            filters.add(filter("record_date", FilterOperation.LESSER_THAN_OR_EQUAL_TO, days.to()));
        });
        return QueryBuilder.buildForSharedRows(CorporateActionEntity.SEARCHABLE_FIELDS, filters);
    }

    private static QueryFilter naming(String word) {
        return QueryFilter.builder().anyOf(Stream.of("stock_code", "stock_name", "to_stock_code", "to_stock_name")
                .map(key -> filter(key, FilterOperation.CONTAINS_TEXT, word)).toList()).build();
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
