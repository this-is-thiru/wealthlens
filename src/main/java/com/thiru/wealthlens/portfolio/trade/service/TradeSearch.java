package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's trades that hold every word of a text, each in any of the trade's stock code, stock name, broker, buy or sell, or day, whatever
 * its case (W-683). Matched by the database, so a page of matches is a full page.
 */
record TradeSearch(UserMail userMail, String text) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** All or part of a day written yyyy-MM-dd; a word of anything else can be in no day. */
    private static final Pattern PART_OF_A_DAY = Pattern.compile("[0-9-]+");

    Specification<TransactionEntity> matching() {
        return Specification.allOf(WHITESPACE.splitAsStream(text.strip()).map(this::holding).toList());
    }

    private Specification<TransactionEntity> holding(String word) {
        Specification<TransactionEntity> named = QueryBuilder.build(userMail, TransactionEntity.SEARCHABLE_FIELDS, List.of(QueryFilter.builder()
                .anyOf(Stream.of("stock_code", "stock_name", "broker_name", "transaction_type")
                        .map(key -> QueryFilter.builder().filterKey(key).operation(FilterOperation.CONTAINS_TEXT).value(word).build()).toList())
                .build()));
        return PART_OF_A_DAY.matcher(word).matches() ? named.or(tradedOn(word)) : named;
    }

    private Specification<TransactionEntity> tradedOn(String partOfDay) {
        Specification<TransactionEntity> owned = QueryBuilder.build(userMail, TransactionEntity.SEARCHABLE_FIELDS, List.of());
        return owned.and((trade, _, criteria) -> criteria.like(criteria.function("to_char", String.class, trade.get("transactionDate"),
                criteria.literal("YYYY-MM-DD")), "%" + partOfDay + "%"));
    }
}
