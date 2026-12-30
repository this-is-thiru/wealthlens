package com.thiru.wealthlens.portfolio.holding.service.ledger;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.instrument.service.StockSearch;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/**
 * What the database is asked of each table for the entries a caller wants, so no row is read to be dropped (W-956).
 *
 * @param removed the entries that no longer count, or those that do
 * @param ids the only entries wanted, where named
 */
record HoldingEntrySearch(String email, boolean removed, Optional<Collection<String>> ids, HoldingEntryFilter filter, Optional<DatePeriod> period) {

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException if the days are not a period (see {@link DatePeriod#of}) */
    HoldingEntrySearch(String email, boolean removed, Optional<Collection<String>> ids, HoldingEntryFilter filter) {
        this(email, removed, ids, filter, DatePeriod.of(filter.from(), filter.to()));
    }

    /** Whether the table of this kind can hold a wanted entry: only a trade has a side or comes from a corporate action. */
    boolean covers(HoldingEntryKind kind) {
        boolean tradesAlone = filter.side() != null || Boolean.TRUE.equals(filter.fromCorporateAction());
        return (filter.kind() == null || filter.kind() == kind) && (kind == HoldingEntryKind.TRADE || !tradesAlone);
    }

    Specification<TransactionEntity> trades() {
        Specification<TransactionEntity> counted = (row, _, criteria) -> removed ? criteria.isNotNull(row.get("voidedAt"))
                : criteria.isNull(row.get("voidedAt"));
        return counted.and(entriesDatedBy("transactionDate")).and(is("brokerName", filter.brokerName()))
                .and(is("transactionType", filter.side())).and(madeAsAsked());
    }

    Specification<SecurityMovementEntity> movements() {
        return HoldingEntrySearch.<SecurityMovementEntity>is("voided", removed).and(entriesDatedBy("movementDate"))
                .and(is("brokerName", filter.brokerName()));
    }

    Specification<CustodyTransferEntity> transfers() {
        Specification<CustodyTransferEntity> eitherBroker = filter.brokerName() == null ? Specification.unrestricted()
                : HoldingEntrySearch.<CustodyTransferEntity>is("fromBroker", filter.brokerName()).or(is("toBroker", filter.brokerName()));
        return HoldingEntrySearch.<CustodyTransferEntity>is("voided", removed).and(entriesDatedBy("transferDate")).and(eitherBroker);
    }

    /** The latest day first, or the latest removed, and within a day the latest entered; unknown ones last. */
    Sort latestFirst(String day) {
        Sort byDay = Sort.by(latest(day), latest("auditMetadata.createdAt"), Sort.Order.desc("id"));
        return removed ? Sort.by(latest("voidedAt")).and(byDay) : byDay;
    }

    private static Sort.Order latest(String property) {
        return Sort.Order.desc(property).nullsLast();
    }

    private Specification<TransactionEntity> madeAsAsked() {
        if (filter.fromCorporateAction() == null) {
            return Specification.unrestricted();
        }
        return (row, _, criteria) -> filter.fromCorporateAction() ? criteria.isNotNull(row.get("corporateActionType"))
                : criteria.isNull(row.get("corporateActionType"));
    }

    /** What every table answers alike, but for the name of its day. */
    private <T> Specification<T> entriesDatedBy(String day) {
        Specification<T> owned = is("email", email);
        Specification<T> named = ids.<Specification<T>>map(wanted -> (row, _, _) -> row.get("id").in(wanted))
                .orElseGet(Specification::unrestricted);
        Specification<T> within = period.<Specification<T>>map(days -> (row, _, criteria) -> criteria.between(row.get(day), days.from(), days.to()))
                .orElseGet(Specification::unrestricted);
        Specification<T> searched = filter.search() == null ? Specification.unrestricted() : StockSearch.named(filter.search());
        Specification<T> ofKind = filter.instrumentKind() == null ? Specification.unrestricted() : StockSearch.ofKind(filter.instrumentKind());
        return owned.and(named).and(within).and(searched).and(ofKind).and(is("stockCode", filter.stockCode()))
                .and(is("accountHolderId", filter.accountHolderId()));
    }

    /** Rows holding the value; one not given narrows nothing. */
    private static <T> Specification<T> is(String property, Object value) {
        return value == null ? Specification.unrestricted() : (row, _, criteria) -> criteria.equal(row.get(property), value);
    }
}
