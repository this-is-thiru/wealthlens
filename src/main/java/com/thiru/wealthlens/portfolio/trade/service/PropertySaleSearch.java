package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's property sales (W-729): those acquired in the mode given, if any, that hold every word of the text, each in any of the
 * property's name, how it was acquired, its kind, or the day it was bought or sold, whatever its case. Matched by the database, so a
 * page of matches is a full page.
 */
record PropertySaleSearch(UserMail userMail, Optional<String> text, Optional<AcquisitionMode> acquisitionMode) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** All or part of a day written yyyy-MM-dd; a word of anything else can be in no day. */
    private static final Pattern PART_OF_A_DAY = Pattern.compile("[0-9-]+");

    Specification<TradeOutcomeEntity> matching() {
        Stream<QueryFilter> facts = Stream.concat(Stream.of(filter("asset_type", FilterOperation.EQUALS, AssetType.LAND_OR_BUILDING)),
                acquisitionMode.stream().map(mode -> filter("acquisition_mode", FilterOperation.EQUALS, mode)));
        Stream<Specification<TradeOutcomeEntity>> words = text.filter(typed -> !typed.isBlank()).stream()
                .flatMap(typed -> WHITESPACE.splitAsStream(typed.strip())).map(this::holding);
        return Specification.allOf(Stream.concat(Stream.of(owned(facts.toList())), words).toList());
    }

    private Specification<TradeOutcomeEntity> holding(String word) {
        Specification<TradeOutcomeEntity> named = owned(List.of(QueryFilter.builder()
                .anyOf(Stream.of("stock_name", "acquisition_mode", "property_kind")
                        .map(key -> filter(key, FilterOperation.CONTAINS_TEXT, word)).toList()).build()));
        return PART_OF_A_DAY.matcher(word).matches() ? named.or(on("buyDate", word)).or(on("sellDate", word)) : named;
    }

    private static Specification<TradeOutcomeEntity> on(String day, String partOfDay) {
        return (sale, _, criteria) -> criteria.like(criteria.function("to_char", String.class, sale.get(day),
                criteria.literal("YYYY-MM-DD")), "%" + partOfDay + "%");
    }

    private Specification<TradeOutcomeEntity> owned(List<QueryFilter> filters) {
        return QueryBuilder.build(userMail, TradeOutcomeEntity.SEARCHABLE_FIELDS, filters);
    }

    private static QueryFilter filter(String filterKey, FilterOperation operation, Object value) {
        return QueryFilter.builder().filterKey(filterKey).operation(operation).value(value).build();
    }
}
