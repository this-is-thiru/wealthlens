package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.repository.CoveredPeriodRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records each broker file's period and computes its holder's coverage on demand. */
@Service
@Transactional
@RequiredArgsConstructor
public class CoveredPeriods {

    private final CoveredPeriodRepository coveredPeriodRepository;
    private final AccountHolders accountHolders;

    public void record(String email, BrokerName broker, String holderId, String fileName, Resolved period) {
        CoveredPeriodEntity row = new CoveredPeriodEntity();
        row.setEmail(email);
        row.setBrokerName(broker);
        row.setAccountHolderId(holderId);
        row.setFileName(fileName);
        row.setCoversFrom(period.range().coversFrom());
        row.setCoversTo(period.range().coversTo());
        row.setPeriodSource(period.source());
        coveredPeriodRepository.save(row);
    }

    public CoverageTimeline timeline(String email, BrokerName broker, Optional<String> holderId) {
        String resolvedHolder = accountHolders.resolve(email, holderId).getId();
        List<Range> periods = coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(email, broker, resolvedHolder)
                .stream().map(row -> new Range(row.getCoversFrom(), row.getCoversTo())).toList();
        return CoverageTimeline.merge(periods);
    }
}
