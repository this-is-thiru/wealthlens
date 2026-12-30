package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's trades that hold every word of a text, each in any of the trade's stock code, stock name, broker, buy or sell, or day, whatever
 * its case (W-683). Matched by the database, so a page of matches is a full page.
 *
 * @param <T> a recorded trade, or one still waiting (W-912); both keep these facts under the same names
 * @param fields the fields the entity may be filtered on
 */
record TradeSearch<T>(UserMail userMail, Map<String, SearchableField> fields, String text) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** All or part of a day written yyyy-MM-dd; a word of anything else can be in no day. */
    private static final Pattern PART_OF_A_DAY = Pattern.compile("[0-9-]+");

    Specification<T> matching() {
        return Specification.allOf(WHITESPACE.splitAsStream(text.strip()).map(this::holding).toList());
    }

    private Specification<T> holding(String word) {
        Specification<T> named = QueryBuilder.build(userMail, fields, List.of(QueryFilter.builder()
                .anyOf(Stream.of("stock_code", "stock_name", "broker_name", "transaction_type")
                        .map(key -> QueryFilter.builder().filterKey(key).operation(FilterOperation.CONTAINS_TEXT).value(word).build()).toList())
                .build()));
        return PART_OF_A_DAY.matcher(word).matches() ? named.or(tradedOn(word)) : named;
    }

    private Specification<T> tradedOn(String partOfDay) {
        Specification<T> owned = QueryBuilder.build(userMail, fields, List.of());
        return owned.and((trade, _, criteria) -> criteria.like(criteria.function("to_char", String.class, trade.get("transactionDate"),
                criteria.literal("YYYY-MM-DD")), "%" + partOfDay + "%"));
    }
}
