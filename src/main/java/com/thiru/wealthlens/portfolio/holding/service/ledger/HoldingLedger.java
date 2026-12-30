package com.thiru.wealthlens.portfolio.holding.service.ledger;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingAcquisition;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryTotals;
import com.thiru.wealthlens.portfolio.holding.dto.RemovedEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * How a user's shares came and went, from every table that records it (W-540q11). A reader of a holding's history asks here and not
 * {@link TransactionRepository}, which holds trades alone: an allotted share's sale is there and its arrival is not.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingLedger {

    private static final Comparator<HoldingEntry> OLDEST_FIRST = Comparator.comparing(HoldingEntry::date,
            Comparator.nullsFirst(Comparator.naturalOrder()));

    private static final Comparator<HoldingEntry> NEWEST_FIRST = Comparator.comparing(HoldingEntry::date,
            Comparator.nullsLast(Comparator.reverseOrder()));
    private static final Comparator<HoldingEntry> LATEST_REMOVED_FIRST = Comparator.comparing(HoldingLedger::removedAt,
            Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder())).thenComparing(NEWEST_FIRST);

    /** The order rows were entered in; those older than the creation time come first. */
    private static final Sort AS_MADE = Sort.by(Sort.Order.asc("auditMetadata.createdAt").nullsFirst(), Sort.Order.asc("id"));

    /** As many as the largest page holds. */
    private static final int MOST_IDS = 200;

    private final TransactionRepository transactionRepository;
    private final TradeAmendmentRepository tradeAmendmentRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final CustodyTransferRepository custodyTransferRepository;
    private final CustodyTransferLotRepository custodyTransferLotRepository;
    private final UserChargeService userChargeService;
    private final InstrumentService instrumentService;
    private final AccountHolders accountHolders;

    /** Every live entry, oldest first; within a day movements, then transfers, then trades in the order they were made. */
    public List<HoldingEntry> entriesOf(String email) {
        return entriesOf(email, HoldingEntryFilter.everything());
    }

    /** Apply the same selection before paging, adding the totals or exporting the workbook. */
    public List<HoldingEntry> entriesOf(String email, HoldingEntryFilter filter) {
        return oldestFirst(new HoldingEntrySearch(email, false, Optional.empty(), filter));
    }

    private List<HoldingEntry> oldestFirst(HoldingEntrySearch search) {
        List<HoldingEntry> entries = new ArrayList<>();
        if (search.covers(HoldingEntryKind.MOVEMENT)) {
            securityMovementRepository.findAll(search.movements(), AS_MADE).forEach(row -> entries.add(new HoldingEntry.Movement(row)));
        }
        if (search.covers(HoldingEntryKind.TRANSFER)) {
            custodyTransferRepository.findAll(search.transfers(), AS_MADE).forEach(row -> entries.add(new HoldingEntry.Transfer(row)));
        }
        if (search.covers(HoldingEntryKind.TRADE)) {
            List<TransactionEntity> trades = transactionRepository.findAll(search.trades(), AS_MADE);
            Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(search.email(),
                    trades.stream().map(TransactionEntity::getId).toList());
            trades.forEach(trade -> entries.add(new HoldingEntry.Trade(trade, Optional.ofNullable(charges.get(trade.getId())))));
        }
        entries.sort(OLDEST_FIRST);
        return List.copyOf(entries);
    }

    /** The entries as an answer gives them, each with what its stock is, the kinds read together (W-913). */
    public Page<HoldingEntryResponse> withKinds(Page<HoldingEntry> entries) {
        Map<String, InstrumentKind> kinds = kindsOf(entries.getContent());
        Map<String, String> holders = holdersOf(entries.getContent());
        return entries.map(entry -> HoldingEntryResponse.from(entry, Optional.ofNullable(kinds.get(entry.stockCode())))
                .withAccountHolderName(holders.get(entry.accountHolderId())));
    }

    /** One entry, as {@link #withKinds} gives a page of them. */
    public HoldingEntryResponse withKind(HoldingEntry entry) {
        return HoldingEntryResponse.from(entry, Optional.ofNullable(kindsOf(List.of(entry)).get(entry.stockCode())))
                .withAccountHolderName(holdersOf(List.of(entry)).get(entry.accountHolderId()));
    }

    private Map<String, String> holdersOf(List<HoldingEntry> entries) {
        return accountHolders.names(entries.stream().map(HoldingEntry::accountHolderId).collect(Collectors.toSet()));
    }

    private Map<String, InstrumentKind> kindsOf(List<HoldingEntry> entries) {
        return instrumentService.kindsOf(entries.stream().map(HoldingEntry::stockCode).filter(Objects::nonNull).collect(Collectors.toSet()));
    }

    /** What all the wanted entries add up to, not one page of them (W-715). */
    public HoldingEntryTotals totals(String email, HoldingEntryFilter filter) {
        return HoldingEntryTotals.of(entriesOf(email, filter));
    }

    public Page<HoldingEntry> newestFirst(String email, HoldingEntryFilter filter, Pageable pageable) {
        return latestFirst(new HoldingEntrySearch(email, false, Optional.empty(), filter), pageable);
    }

    /** A page is at most the latest rows of one table, so that many are asked of each; within a day trades, then transfers, then movements. */
    private Page<HoldingEntry> latestFirst(HoldingEntrySearch search, Pageable pageable) {
        int reach = (int) Math.min(Integer.MAX_VALUE, pageable.getOffset() + pageable.getPageSize());
        List<Page<? extends HoldingEntry>> tables = new ArrayList<>();
        if (search.covers(HoldingEntryKind.TRADE)) {
            tables.add(transactionRepository.findAll(search.trades(), PageRequest.of(0, reach, search.latestFirst("transactionDate")))
                    .map(row -> new HoldingEntry.Trade(row, Optional.empty())));
        }
        if (search.covers(HoldingEntryKind.TRANSFER)) {
            tables.add(custodyTransferRepository.findAll(search.transfers(), PageRequest.of(0, reach, search.latestFirst("transferDate")))
                    .map(HoldingEntry.Transfer::new));
        }
        if (search.covers(HoldingEntryKind.MOVEMENT)) {
            tables.add(securityMovementRepository.findAll(search.movements(), PageRequest.of(0, reach, search.latestFirst("movementDate")))
                    .map(HoldingEntry.Movement::new));
        }
        List<HoldingEntry> page = tables.stream().<HoldingEntry>flatMap(table -> table.getContent().stream())
                .sorted(search.removed() ? LATEST_REMOVED_FIRST : NEWEST_FIRST)
                .skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        return new PageImpl<>(withCharges(search.email(), page), pageable, tables.stream().mapToLong(Page::getTotalElements).sum());
    }

    private List<HoldingEntry> withCharges(String email, List<HoldingEntry> entries) {
        Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(email, tradeIds(entries));
        return entries.stream().map(entry -> entry instanceof HoldingEntry.Trade(var row, _)
                ? new HoldingEntry.Trade(row, Optional.ofNullable(charges.get(row.getId()))) : entry).toList();
    }

    private static List<String> tradeIds(List<HoldingEntry> entries) {
        return entries.stream().filter(HoldingEntry.Trade.class::isInstance).map(HoldingEntry::id).toList();
    }

    /** The user's entries that no longer count, narrowed the same way, the latest removed first and those of an unknown day last (W-834). */
    public Page<RemovedEntryResponse> removed(String email, HoldingEntryFilter filter, Pageable pageable) {
        Page<HoldingEntry> entries = latestFirst(new HoldingEntrySearch(email, true, Optional.empty(), filter), pageable);
        Map<String, String> tradeReasons = tradeAmendmentRepository.findByEmailAndKindAndTransactionIdIn(email, AmendmentKind.VOID,
                tradeIds(entries.getContent())).stream()
                .collect(Collectors.toMap(TradeAmendmentEntity::getTransactionId, TradeAmendmentEntity::getReason, (_, later) -> later));
        Map<String, InstrumentKind> kinds = kindsOf(entries.getContent());
        Map<String, String> holders = holdersOf(entries.getContent());
        return entries.map(entry -> removedEntry(entry, tradeReasons, HoldingEntryResponse.from(entry, Optional.ofNullable(kinds.get(entry.stockCode())))
                .withAccountHolderName(holders.get(entry.accountHolderId()))));
    }

    private static RemovedEntryResponse removedEntry(HoldingEntry entry, Map<String, String> tradeReasons, HoldingEntryResponse response) {
        return new RemovedEntryResponse(response, removedAt(entry), switch (entry) {
            case HoldingEntry.Trade(var row, _) -> tradeReasons.get(row.getId());
            case HoldingEntry.Movement(var row) -> row.getVoidReason();
            case HoldingEntry.Transfer(var row) -> row.getVoidReason();
        });
    }

    private static LocalDateTime removedAt(HoldingEntry entry) {
        return switch (entry) {
            case HoldingEntry.Trade(var row, _) -> row.getVoidedAt();
            case HoldingEntry.Movement(var row) -> row.getVoidedAt();
            case HoldingEntry.Transfer(var row) -> row.getVoidedAt();
        };
    }

    /** The user's live entries among these ids, newest first (W-668); an id that is unknown, voided or another user's is left out. */
    public Page<HoldingEntry> newestFirst(String email, Collection<String> ids, HoldingEntryFilter filter, Pageable pageable) {
        if (ids.size() > MOST_IDS) {
            throw new BadRequestException("Ask for at most " + MOST_IDS + " entries at once, not " + ids.size());
        }
        return latestFirst(new HoldingEntrySearch(email, false, Optional.of(ids), filter), pageable);
    }

    /** One live entry of the user, whichever table holds it; empty for another user's. */
    public Optional<HoldingEntry> entryOf(String email, String id) {
        Optional<HoldingEntry> trade = transactionRepository.findById(id)
                .filter(row -> isLive(email, row))
                .map(row -> new HoldingEntry.Trade(row, userChargeService.findOptionalForTransaction(email, id)));
        return trade
                .or(() -> securityMovementRepository.findById(id).filter(row -> isLive(email, row))
                        .map(HoldingEntry.Movement::new))
                .or(() -> custodyTransferRepository.findById(id).filter(row -> isLive(email, row))
                        .map(HoldingEntry.Transfer::new));
    }

    /**
     * The entry behind each id of {@code AssetEntity.buyTransactionIds}, which names a trade, a movement or, for a lot moved between
     * brokers, the lot itself. An id no record explains is left out. The ids are read as given, so they come from the caller's own lots.
     */
    public Map<String, HoldingAcquisition> acquisitionsOf(Collection<String> buyIds) {
        if (buyIds.isEmpty()) {
            return Map.of();
        }
        Map<String, HoldingAcquisition> acquisitions = new HashMap<>();
        custodyTransferLotRepository.findByDestinationLotIdIn(buyIds).forEach(lot -> acquisitions.put(lot.getDestinationLotId(),
                new HoldingAcquisition(HoldingEntryKind.TRANSFER, lot.getTransferId())));
        securityMovementRepository.findAllById(buyIds)
                .forEach(row -> acquisitions.put(row.getId(), new HoldingAcquisition(HoldingEntryKind.MOVEMENT, row.getId())));
        transactionRepository.findAllById(buyIds)
                .forEach(row -> acquisitions.put(row.getId(), new HoldingAcquisition(HoldingEntryKind.TRADE, row.getId())));
        return Map.copyOf(acquisitions);
    }

    /** The first and last day each of the user's holdings of these stocks was traded; a holding never traded is not there (W-661). */
    public Map<HoldingKey, DatePeriod> tradedDaysOf(String email, Collection<String> stockCodes) {
        if (stockCodes.isEmpty()) {
            return Map.of();
        }
        return transactionRepository.findRecordedInTradeOrder(email, stockCodes).stream()
                .filter(trade -> trade.getVoidedAt() == null && trade.getTransactionDate() != null)
                .collect(Collectors.toMap(HoldingKey::of, trade -> new DatePeriod(trade.getTransactionDate(), trade.getTransactionDate()),
                        (earlier, later) -> new DatePeriod(earlier.from(), later.to())));
    }

    private static boolean isLive(String email, SecurityMovementEntity movement) {
        return email.equals(movement.getEmail()) && !movement.isVoided();
    }

    private static boolean isLive(String email, CustodyTransferEntity transfer) {
        return email.equals(transfer.getEmail()) && !transfer.isVoided();
    }

    private static boolean isLive(String email, TransactionEntity trade) {
        return email.equals(trade.getEmail()) && trade.getVoidedAt() == null;
    }
}
