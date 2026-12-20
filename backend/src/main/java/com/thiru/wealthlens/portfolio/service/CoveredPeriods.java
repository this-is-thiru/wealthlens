package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.service.PendingTradeRelease.CoverageGapClosed;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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

    public CoverageTimeline timeline(String email, BrokerName broker, Optional<String> holderId) {
        String resolvedHolder = accountHolders.resolve(email, holderId).getId();
        return timelineForHolder(email, broker, resolvedHolder);
    }

    @Transactional(readOnly = true)
    CoverageTimeline timelineForHolder(String email, BrokerName broker, String holderId) {
        return CoverageTimeline.merge(periods(email, broker, holderId).stream().map(Resolved::range).toList());
    }

    @Transactional(readOnly = true)
    public List<Range> blockingGaps(String email, BrokerName broker, String holderId) {
        return CoverageTimeline.blockingGaps(periods(email, broker, holderId));
    }

    static List<AssetEntity> lotsAfterGap(List<AssetEntity> lots, List<Range> gaps, LocalDate saleDate) {
        return CoverageTimeline.lastBlockingDayBefore(gaps, saleDate)
                .map(cutoff -> lots.stream()
                        .filter(lot -> !Objects.requireNonNullElse(lot.getAvailableFrom(), lot.getTransactionDate()).isBefore(cutoff))
                        .toList())
                .orElse(lots);
    }

    private List<Resolved> periods(String email, BrokerName broker, String holderId) {
        return coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(email, broker, holderId)
                .stream().map(row -> new Resolved(new Range(row.getCoversFrom(), row.getCoversTo()), row.getPeriodSource())).toList();
    }
}
