package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.data.jpa.domain.Specification;

/** Picks, in the database, the rows of any table naming a stock by {@code stockCode} and {@code stockName}, so each list searches alike (W-956). */
public final class StockSearch {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String STOCK_CODE = "stockCode";
    private static final Map<String, SearchableField> NAMED_BY = Map.of("stock_code", SearchableField.text(STOCK_CODE),
            "stock_name", SearchableField.text("stockName"));

    private StockSearch() {
    }

    /** Rows whose stock's code or name holds every word typed, whatever its case; a blank text narrows nothing. */
    public static <T> Specification<T> named(String typed) {
        if (typed.isBlank()) {
            return Specification.unrestricted();
        }
        return QueryBuilder.buildForSharedRows(NAMED_BY, WHITESPACE.splitAsStream(typed.strip())
                .map(word -> QueryFilter.builder().anyOf(NAMED_BY.keySet().stream()
                        .map(key -> QueryFilter.builder().filterKey(key).operation(FilterOperation.CONTAINS_TEXT).value(word).build()).toList())
                        .build()).toList());
    }

    /** Rows whose stock is of the kind on file. */
    public static <T> Specification<T> ofKind(InstrumentKind kind) {
        return (row, query, criteria) -> {
            var codes = query.subquery(String.class);
            var instrument = codes.from(InstrumentEntity.class);
            codes.select(instrument.get(STOCK_CODE)).where(criteria.equal(instrument.get("kind"), kind));
            return row.get(STOCK_CODE).in(codes);
        };
    }
}
