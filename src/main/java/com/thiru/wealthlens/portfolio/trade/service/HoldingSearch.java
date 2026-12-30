package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's lots of the stocks whose code or name holds every word of the text, whatever its case, and that are of the kind on file, where
 * given (W-932). Matched by the database and by stock, not by lot: two lots of one holding can carry different names, and a holding is
 * exported whole or not at all.
 */
record HoldingSearch(UserMail userMail, Optional<String> text, Optional<InstrumentKind> instrumentKind) {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String STOCK_CODE = "stockCode";
    private static final Map<String, SearchableField> NAMED_BY = Map.of("stock_code", SearchableField.text(STOCK_CODE),
            "stock_name", SearchableField.text("stockName"));

    Specification<AssetEntity> matching() {
        return Specification.allOf(Stream.concat(text.filter(typed -> !typed.isBlank()).map(HoldingSearch::wordsOf).map(this::named).stream(),
                instrumentKind.map(HoldingSearch::ofKind).stream()).toList());
    }

    private static List<QueryFilter> wordsOf(String typed) {
        return WHITESPACE.splitAsStream(typed.strip()).map(word -> QueryFilter.builder().anyOf(NAMED_BY.keySet().stream()
                .map(key -> QueryFilter.builder().filterKey(key).operation(FilterOperation.CONTAINS_TEXT).value(word).build()).toList())
                .build()).toList();
    }

    private Specification<AssetEntity> named(List<QueryFilter> words) {
        Specification<AssetEntity> holdingEveryWord = QueryBuilder.build(userMail, NAMED_BY, words);
        return (lot, query, criteria) -> {
            var codes = query.subquery(String.class);
            var other = codes.from(AssetEntity.class);
            codes.select(other.get(STOCK_CODE)).where(holdingEveryWord.toPredicate(other, query, criteria));
            return lot.get(STOCK_CODE).in(codes);
        };
    }

    private static Specification<AssetEntity> ofKind(InstrumentKind kind) {
        return (lot, query, criteria) -> {
            var codes = query.subquery(String.class);
            var instrument = codes.from(InstrumentEntity.class);
            codes.select(instrument.get(STOCK_CODE)).where(criteria.equal(instrument.get("kind"), kind));
            return lot.get(STOCK_CODE).in(codes);
        };
    }
}
