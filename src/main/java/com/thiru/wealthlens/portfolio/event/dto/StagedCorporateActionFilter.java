package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.util.StringUtils;

/**
 * What an admin narrows the staged exchange actions to (W-926). Each part is optional. Matched by the database, so a page of matches is a
 * full page.
 *
 * @param search each of its words is in the exchange's code, the company's name, the ISIN or the purpose as the exchange wrote it, whatever its case
 * @param exchange NSE or BSE, whatever its case
 * @param type the kind of action the row proposes; a row that proposes none is left out
 * @param from the first ex-date kept, given together with {@code to}; a row without an ex-date is then left out
 */
public record StagedCorporateActionFilter(StagedCorporateActionStatus status, String search, String exchange, CorporateActionType type,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    public Specification<StagedCorporateActionEntity> matching() {
        List<QueryFilter> filters = new ArrayList<>();
        if (status != null) {
            filters.add(filter("status", FilterOperation.EQUALS, status.name()));
        }
        if (StringUtils.hasText(search)) {
            WHITESPACE.splitAsStream(search.strip()).map(StagedCorporateActionFilter::naming).forEach(filters::add);
        }
        if (StringUtils.hasText(exchange)) {
            filters.add(filter("source_exchange", FilterOperation.EQUALS, exchange.strip().toUpperCase(Locale.ROOT)));
        }
        if (type != null) {
            filters.add(filter("proposed_type", FilterOperation.EQUALS, type.name()));
        }
        DatePeriod.of(from, to).ifPresent(days -> {
            filters.add(filter("ex_date", FilterOperation.GREATER_THAN_OR_EQUAL_TO, days.from()));
            filters.add(filter("ex_date", FilterOperation.LESSER_THAN_OR_EQUAL_TO, days.to()));
        });
        return QueryBuilder.buildForSharedRows(StagedCorporateActionEntity.SEARCHABLE_FIELDS, filters);
    }

    private static QueryFilter naming(String word) {
        return QueryFilter.builder().anyOf(Stream.of("exchange_code", "company_name", "isin", "raw_purpose")
                .map(key -> filter(key, FilterOperation.CONTAINS_TEXT, word)).toList()).build();
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
