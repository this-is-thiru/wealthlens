package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.StockSearch;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's lots of the stocks whose code or name holds every word of the text, whatever its case, and that are of the kind on file, where
 * given (W-932). Matched by the database and by stock, not by lot: two lots of one holding can carry different names, and a holding is
 * exported whole or not at all.
 */
record HoldingSearch(UserMail userMail, Optional<String> text, Optional<InstrumentKind> instrumentKind) {

    private static final String STOCK_CODE = "stockCode";

    Specification<AssetEntity> matching() {
        return Specification.allOf(Stream.concat(text.filter(typed -> !typed.isBlank()).map(this::named).stream(),
                instrumentKind.map(StockSearch::<AssetEntity>ofKind).stream()).toList());
    }

    private Specification<AssetEntity> named(String typed) {
        Specification<AssetEntity> holdingEveryWord = QueryBuilder.<AssetEntity>build(userMail, Map.of(), List.of()).and(StockSearch.named(typed));
        return (lot, query, criteria) -> {
            var codes = query.subquery(String.class);
            var other = codes.from(AssetEntity.class);
            codes.select(other.get(STOCK_CODE)).where(holdingEveryWord.toPredicate(other, query, criteria));
            return lot.get(STOCK_CODE).in(codes);
        };
    }
}
