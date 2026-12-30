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
import org.springframework.data.domain.Pageable;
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
        return oldestFirst(email, securityMovementRepository.findByEmailAndVoidedFalse(email),
                custodyTransferRepository.findByEmailAndVoidedFalse(email),
                transactionRepository.findRecordedInTradeOrder(email).stream().filter(trade -> trade.getVoidedAt() == null).toList());
    }

    private List<HoldingEntry> oldestFirst(String email, List<SecurityMovementEntity> movements, List<CustodyTransferEntity> transfers,
            List<TransactionEntity> trades) {
        List<HoldingEntry> entries = new ArrayList<>();
        movements.forEach(row -> entries.add(new HoldingEntry.Movement(row)));
        transfers.forEach(row -> entries.add(new HoldingEntry.Transfer(row)));
        Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(email,
                trades.stream().map(TransactionEntity::getId).toList());
        trades.forEach(trade -> entries.add(new HoldingEntry.Trade(trade, Optional.ofNullable(charges.get(trade.getId())))));
        entries.sort(OLDEST_FIRST);
        return List.copyOf(entries);
    }

    /** Apply the same selection before paging, adding the totals or exporting the workbook. */
    public List<HoldingEntry> entriesOf(String email, HoldingEntryFilter filter) {
        return matching(entriesOf(email), filter);
    }

    private List<HoldingEntry> matching(List<HoldingEntry> entries, HoldingEntryFilter filter) {
        List<HoldingEntry> candidates = entries.stream().filter(filter.matchingEntryFields()).toList();
        if (filter.instrumentKind() == null) {
            return candidates;
        }
        Map<String, InstrumentKind> kinds = kindsOf(candidates);
        return candidates.stream().filter(entry -> kinds.get(entry.stockCode()) == filter.instrumentKind()).toList();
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
        return page(entriesOf(email, filter).reversed(), pageable);
    }

    /** The user's entries that no longer count, narrowed the same way, the latest removed first and those of an unknown day last (W-834). */
    public Page<RemovedEntryResponse> removed(String email, HoldingEntryFilter filter, Pageable pageable) {
        Map<String, String> tradeReasons = tradeAmendmentRepository.findByEmailAndKind(email, AmendmentKind.VOID).stream()
                .collect(Collectors.toMap(TradeAmendmentEntity::getTransactionId, TradeAmendmentEntity::getReason, (_, later) -> later));
        List<HoldingEntry> entries = matching(oldestFirst(email, securityMovementRepository.findByEmailAndVoidedTrue(email),
                custodyTransferRepository.findByEmailAndVoidedTrue(email), transactionRepository.findByEmailAndVoidedAtIsNotNull(email)), filter);
        Map<String, InstrumentKind> kinds = kindsOf(entries);
        Map<String, String> holders = holdersOf(entries);
        List<RemovedEntryResponse> removed = entries.reversed().stream()
                .map(entry -> removedEntry(entry, tradeReasons, HoldingEntryResponse.from(entry, Optional.ofNullable(kinds.get(entry.stockCode())))
                        .withAccountHolderName(holders.get(entry.accountHolderId()))))
                .sorted(Comparator.comparing(RemovedEntryResponse::removedAt, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
        return new PageImpl<>(removed.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList(), pageable, removed.size());
    }

    private static RemovedEntryResponse removedEntry(HoldingEntry entry, Map<String, String> tradeReasons, HoldingEntryResponse response) {
        return switch (entry) {
            case HoldingEntry.Trade(var row, _) -> new RemovedEntryResponse(response, row.getVoidedAt(), tradeReasons.get(row.getId()));
            case HoldingEntry.Movement(var row) -> new RemovedEntryResponse(response, row.getVoidedAt(), row.getVoidReason());
            case HoldingEntry.Transfer(var row) -> new RemovedEntryResponse(response, row.getVoidedAt(), row.getVoidReason());
        };
    }

    /** The user's live entries among these ids, newest first (W-668); an id that is unknown, voided or another user's is left out. */
    public Page<HoldingEntry> newestFirst(String email, Collection<String> ids, HoldingEntryFilter filter, Pageable pageable) {
        if (ids.size() > MOST_IDS) {
            throw new BadRequestException("Ask for at most " + MOST_IDS + " entries at once, not " + ids.size());
        }
        List<HoldingEntry> entries = oldestFirst(email,
                securityMovementRepository.findAllById(ids).stream().filter(row -> isLive(email, row)).toList(),
                custodyTransferRepository.findAllById(ids).stream().filter(row -> isLive(email, row)).toList(),
                transactionRepository.findAllById(ids).stream().filter(row -> isLive(email, row)).toList());
        return page(matching(entries, filter).reversed(), pageable);
    }

    private static Page<HoldingEntry> page(List<HoldingEntry> entries, Pageable pageable) {
        List<HoldingEntry> page = entries.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        return new PageImpl<>(page, pageable, entries.size());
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
