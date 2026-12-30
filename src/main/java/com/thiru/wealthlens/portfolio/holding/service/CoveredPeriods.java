package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.AccountCoverage;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer.BlockingGap;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer.HeldSale;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease.CoverageGapClosed;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records each broker file's period and computes its holder's coverage on demand. */
@Service
@Transactional
@RequiredArgsConstructor
public class CoveredPeriods {

    private final CoveredPeriodRepository coveredPeriodRepository;
    private final AccountHolders accountHolders;
    private final PendingTradeRepository pendingTradeRepository;
    private final InstrumentService instrumentService;

    private final ApplicationEventPublisher events;

    public void record(String email, BrokerName broker, String holderId, String fileName, Resolved period) {
        List<Resolved> stored = periods(email, broker, holderId);
        CoveredPeriodEntity row = new CoveredPeriodEntity();
        row.setEmail(email);
        row.setBrokerName(broker);
        row.setAccountHolderId(holderId);
        row.setFileName(fileName);
        row.setCoversFrom(period.range().coversFrom());
        row.setCoversTo(period.range().coversTo());
        row.setPeriodSource(period.source());
        coveredPeriodRepository.save(row);
        List<Range> before = CoverageTimeline.blockingGaps(stored);
        if (!before.isEmpty()) {
            List<Resolved> updated = new ArrayList<>(stored);
            updated.add(period);
            if (!CoverageTimeline.blockingGaps(updated).containsAll(before)) {
                events.publishEvent(new CoverageGapClosed(email, broker, holderId));
            }
        }
    }

    @Transactional(readOnly = true)
    public CoverageTimelineAnswer timeline(String email, BrokerName broker, Optional<String> holderId) {
        String resolvedHolder = accountHolders.resolve(email, holderId).getId();
        List<Resolved> stored = periods(email, broker, resolvedHolder);
        List<PendingTradeEntity> held = CoverageTimeline.blockingGaps(stored).isEmpty() ? List.of() : salesWithoutShares(email);
        return answerOf(new BrokerHolder(broker, resolvedHolder), stored, held, stockNames(held));
    }

    /** Every broker and holder of the user's with a file on record, by broker then holder (W-723). */
    @Transactional(readOnly = true)
    public List<AccountCoverage> timelines(String email) {
        Map<BrokerHolder, List<Resolved>> stored = coveredPeriodRepository.findByEmail(email).stream().collect(Collectors.groupingBy(
                row -> new BrokerHolder(row.getBrokerName(), row.getAccountHolderId()),
                Collectors.mapping(CoveredPeriods::periodOf, Collectors.toList())));
        List<PendingTradeEntity> held = stored.isEmpty() ? List.of() : salesWithoutShares(email);
        Map<String, String> stocks = stockNames(held);
        Map<String, String> holders = accountHolders.names(stored.keySet().stream().map(BrokerHolder::holderId).collect(Collectors.toSet()));
        return stored.entrySet().stream()
                .map(account -> new AccountCoverage(account.getKey().broker(), account.getKey().holderId(),
                        answerOf(account.getKey(), account.getValue(), held, stocks), holders.get(account.getKey().holderId())))
                .sorted(Comparator.comparing((AccountCoverage account) -> account.brokerName().name())
                        .thenComparing(AccountCoverage::accountHolderId))
                .toList();
    }

    private List<PendingTradeEntity> salesWithoutShares(String email) {
        return pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                email, PendingTradeStatus.PENDING, PendingReasonCode.EXCEEDS_HOLDING);
    }

    private Map<String, String> stockNames(List<PendingTradeEntity> held) {
        Set<String> codes = held.stream().map(PendingTradeEntity::getStockCode).filter(Objects::nonNull).collect(Collectors.toSet());
        return codes.isEmpty() ? Map.of() : instrumentService.namesOf(codes);
    }

    private static CoverageTimelineAnswer answerOf(BrokerHolder account, List<Resolved> stored, List<PendingTradeEntity> held,
            Map<String, String> stockNames) {
        CoverageTimeline merged = CoverageTimeline.merge(stored.stream().map(Resolved::range).toList());
        List<Range> blocking = CoverageTimeline.blockingGaps(stored);
        Map<Range, List<HeldSale>> heldByGap = new LinkedHashMap<>();
        blocking.forEach(gap -> heldByGap.put(gap, new ArrayList<>()));
        for (PendingTradeEntity row : held) {
            if (row.getBrokerName() != account.broker() || !account.holderId().equals(row.getAccountHolderId())
                    || row.getTransactionDate() == null) {
                continue;
            }
            CoverageTimeline.blockingGapBefore(blocking, row.getTransactionDate())
                    .ifPresent(gap -> heldByGap.get(gap).add(new HeldSale(
                            row.getId(), row.getStockCode(), row.getTransactionDate(), row.getQuantity(),
                            row.getStockCode() == null ? null : stockNames.get(row.getStockCode()))));
        }
        List<BlockingGap> blockingGaps = heldByGap.entrySet().stream()
                .map(entry -> new BlockingGap(entry.getKey().coversFrom(), entry.getKey().coversTo(), entry.getValue()))
                .toList();
        return new CoverageTimelineAnswer(merged.islands(), merged.gaps(), blockingGaps);
    }

    @Transactional(readOnly = true)
    CoverageTimeline timelineForHolder(String email, BrokerName broker, String holderId) {
        return CoverageTimeline.merge(periods(email, broker, holderId).stream().map(Resolved::range).toList());
    }

    @Transactional(readOnly = true)
    public List<Range> blockingGaps(String email, BrokerName broker, String holderId) {
        return CoverageTimeline.blockingGaps(periods(email, broker, holderId));
    }

    /** Every broker and holder of the user's with a file on record, read at once (W-682). */
    @Transactional(readOnly = true)
    public Map<BrokerHolder, List<Range>> blockingGaps(String email) {
        return coveredPeriodRepository.findByEmail(email).stream().collect(Collectors.groupingBy(
                row -> new BrokerHolder(row.getBrokerName(), row.getAccountHolderId()),
                Collectors.collectingAndThen(Collectors.mapping(CoveredPeriods::periodOf, Collectors.toList()), CoverageTimeline::blockingGaps)));
    }

    public static List<AssetEntity> lotsAfterGap(List<AssetEntity> lots, List<Range> gaps, LocalDate saleDate) {
        return CoverageTimeline.lastBlockingDayBefore(gaps, saleDate)
                .map(cutoff -> lots.stream()
                        .filter(lot -> !Objects.requireNonNullElse(lot.getAvailableFrom(), lot.getTransactionDate()).isBefore(cutoff))
                        .toList())
                .orElse(lots);
    }

    private List<Resolved> periods(String email, BrokerName broker, String holderId) {
        return coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(email, broker, holderId)
                .stream().map(CoveredPeriods::periodOf).toList();
    }

    private static Resolved periodOf(CoveredPeriodEntity row) {
        return new Resolved(new Range(row.getCoversFrom(), row.getCoversTo()), row.getPeriodSource());
    }

    /** One holder's account at one broker, which a broker's file covers. */
    public record BrokerHolder(BrokerName broker, String holderId) {
    }
}
