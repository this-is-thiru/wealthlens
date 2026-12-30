package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.HoldingOutcome;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Gives what a perform did the names a page shows (W-923), read once for a whole quarter, after the actions are applied. */
@Component
@RequiredArgsConstructor
class PerformedActionNames {

    private final InstrumentService instrumentService;
    private final AccountHolders accountHolders;

    List<PerformedAction> named(List<PerformedAction> performed) {
        List<HoldingOutcome> holdings = performed.stream().flatMap(action -> action.holdings().stream()).toList();
        Map<String, String> stocks = instrumentService.namesOf(Stream.concat(performed.stream().map(PerformedAction::stockCode),
                holdings.stream().map(HoldingOutcome::stockCode)).collect(Collectors.toSet()));
        Map<String, String> holders = accountHolders.names(holdings.stream().map(HoldingOutcome::accountHolderId).collect(Collectors.toSet()));
        return performed.stream().map(action -> new PerformedAction(action.corporateActionId(), action.type(), action.stockCode(),
                action.recordDate(), action.brokerName(), action.outcome(), action.reason(),
                action.holdings().stream().map(holding -> new HoldingOutcome(holding.stockCode(), holding.brokerName(), holding.accountHolderId(),
                        holding.status(), holding.reason(), stocks.get(holding.stockCode()), holders.get(holding.accountHolderId()))).toList(),
                action.skipReason(), stocks.get(action.stockCode()))).toList();
    }
}
