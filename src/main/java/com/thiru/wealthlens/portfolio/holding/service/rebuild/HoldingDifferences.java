package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.NamedHoldingDifference;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The dry run's differences with their names (W-854), read here so that the replay itself needs neither register. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingDifferences {

    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final InstrumentService instrumentService;
    private final AccountHolders accountHolders;

    /** A page of the user's differences, in {@link HoldingRebuildDryRun#differences}'s order. */
    public Page<NamedHoldingDifference> named(UserMail userMail, Pageable pageable) {
        Page<HoldingDifference> page = holdingRebuildDryRun.differences(userMail, pageable);
        Map<String, String> stockNames = instrumentService.namesOf(page.stream().map(HoldingDifference::stockCode)
                .collect(Collectors.toSet()));
        Map<String, String> holderNames = accountHolders.names(page.stream().map(HoldingDifference::accountHolderId)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return page.map(difference -> new NamedHoldingDifference(difference, Optional.ofNullable(stockNames.get(difference.stockCode())),
                Optional.ofNullable(holderNames.get(difference.accountHolderId()))));
    }
}
