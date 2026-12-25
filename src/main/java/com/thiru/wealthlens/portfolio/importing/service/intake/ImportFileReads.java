package com.thiru.wealthlens.portfolio.importing.service.intake;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.OpeningPositions.Checkpoint;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.trade.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Shares reference reads across the independent transactions of one broker file. */
@Component
@RequiredArgsConstructor
public class ImportFileReads {

    private static final Comparator<PendingTradeEntity> PENDING_ORDER = Comparator.comparing(PendingTradeEntity::getExecutedAt,
            Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(PendingTradeEntity::getFileRow,
                    Comparator.nullsLast(Comparator.naturalOrder()));

    private final CorporateActionRepository corporateActionRepository;
    private final ThreadLocal<FileReads> current = new ThreadLocal<>();
    private final ThreadLocal<GroupReads> group = new ThreadLocal<>();

    public <T> T during(Supplier<T> importFile) {
        if (current.get() != null) {
            throw new IllegalStateException("A broker import is already running on this thread");
        }
        current.set(new FileReads(new HashMap<>(), new HashMap<>(), new HashMap<>()));
        try {
            return importFile.get();
        } finally {
            current.remove();
        }
    }

    public List<CorporateActionEntity> actions(String stockCode, List<CorporateActionType> types) {
        FileReads reads = current.get();
        if (reads == null) {
            return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, types);
        }
        ActionKey key = new ActionKey(stockCode, List.copyOf(types));
        return reads.actions().computeIfAbsent(key, lookup ->
                corporateActionRepository.findByStockCodeAndTypeIn(lookup.stockCode(), lookup.types()));
    }

    public AccountHolderEntity holder(String email, String holderId, Supplier<AccountHolderEntity> resolve) {
        FileReads reads = current.get();
        return reads == null ? resolve.get() : reads.holders().computeIfAbsent(new HolderKey(email, holderId), key -> resolve.get());
    }

    public List<InstrumentAliasEntity> isinAliases(String stockCode, Supplier<List<InstrumentAliasEntity>> read) {
        FileReads reads = current.get();
        return reads == null ? read.get() : reads.isinAliases().computeIfAbsent(stockCode, ignored -> read.get());
    }

    /** Scopes facts that would be invalid after a rollback to one group attempt. */
    public <T> T duringGroup(Set<String> settled, Supplier<T> record) {
        group.set(new GroupReads(settled, new HashSet<>(), new HashMap<>(), new HashSet<>(), new HashMap<>(), new HashMap<>()));
        try {
            return record.get();
        } finally {
            group.remove();
        }
    }

    public Optional<Checkpoint> firstOpening(HoldingKey key, Supplier<Optional<Checkpoint>> read) {
        GroupReads reads = group.get();
        return reads == null ? read.get() : reads.openings().computeIfAbsent(key, ignored -> read.get());
    }

    public boolean isSettled(String key, Supplier<Boolean> read) {
        GroupReads reads = group.get();
        return reads == null ? read.get() : reads.settled().contains(key);
    }

    public void settle(String key) {
        group.get().settled().add(key);
    }

    public void hold(HoldingKey key, Runnable acquire) {
        GroupReads reads = group.get();
        if (reads == null || !reads.locks().contains(key)) {
            acquire.run();
            if (reads != null) {
                reads.locks().add(key);
            }
        }
    }

    public Optional<LocalDate> lastTradeDate(HoldingKey key, Supplier<List<StockLastTrade>> read) {
        GroupReads reads = group.get();
        if (reads == null) {
            return read.get().stream().filter(row -> row.stockCode().equals(key.stockCode()))
                    .map(StockLastTrade::lastTradeDate).findFirst();
        }
        Map<String, LocalDate> dates = reads.lastDates().computeIfAbsent(TradeAccount.of(key), ignored -> {
            Map<String, LocalDate> loaded = new HashMap<>();
            read.get().forEach(row -> loaded.put(row.stockCode(), row.lastTradeDate()));
            return loaded;
        });
        return Optional.ofNullable(dates.get(key.stockCode()));
    }

    public void recorded(HoldingKey key, LocalDate date) {
        GroupReads reads = group.get();
        if (reads != null) {
            Map<String, LocalDate> dates = reads.lastDates().get(TradeAccount.of(key));
            if (dates != null) {
                dates.merge(key.stockCode(), date, (previous, added) -> previous.isAfter(added) ? previous : added);
            }
        }
    }

    public void loadIntake(HoldingKey key, List<PendingTradeEntity> pending, List<TransactionEntity> trades) {
        group.get().intake().put(key, new IntakeRows(new ArrayList<>(pending),
                trades.stream().collect(Collectors.groupingBy(TransactionEntity::getTransactionDate,
                        Collectors.toCollection(ArrayList::new)))));
    }

    public Optional<List<PendingTradeEntity>> pendingRows(HoldingKey key) {
        return intake(key).map(IntakeRows::pending);
    }

    public Optional<List<TransactionEntity>> tradesOn(HoldingKey key, LocalDate date) {
        return intake(key).map(rows -> rows.trades().getOrDefault(date, List.of()));
    }

    public void held(PendingTradeEntity pending) {
        pendingRows(HoldingKey.of(pending)).ifPresent(rows -> {
            rows.add(pending);
            rows.sort(PENDING_ORDER);
        });
    }

    public void transactionCreated(TransactionEntity trade) {
        GroupReads reads = group.get();
        reads.createdTransactions().add(trade.getId());
        intake(HoldingKey.of(trade)).ifPresent(rows ->
                rows.trades().computeIfAbsent(trade.getTransactionDate(), ignored -> new ArrayList<>()).add(trade));
    }

    private Optional<IntakeRows> intake(HoldingKey key) {
        GroupReads reads = group.get();
        return reads == null ? Optional.empty() : Optional.ofNullable(reads.intake().get(key));
    }

    public boolean takeNewTransaction(String transactionId) {
        GroupReads reads = group.get();
        return reads != null && reads.createdTransactions().remove(transactionId);
    }

    private record FileReads(Map<ActionKey, List<CorporateActionEntity>> actions, Map<HolderKey, AccountHolderEntity> holders,
                             Map<String, List<InstrumentAliasEntity>> isinAliases) {
    }

    private record GroupReads(Set<String> settled, Set<HoldingKey> locks, Map<TradeAccount, Map<String, LocalDate>> lastDates,
                              Set<String> createdTransactions, Map<HoldingKey, IntakeRows> intake,
                              Map<HoldingKey, Optional<Checkpoint>> openings) {
    }

    private record IntakeRows(List<PendingTradeEntity> pending, Map<LocalDate, List<TransactionEntity>> trades) {
    }

    private record TradeAccount(String email, BrokerName broker, String holderId) {

        private static TradeAccount of(HoldingKey key) {
            return new TradeAccount(key.email(), key.brokerName(), key.accountHolderId());
        }
    }

    private record ActionKey(String stockCode, List<CorporateActionType> types) {
    }

    private record HolderKey(String email, String holderId) {
    }
}
