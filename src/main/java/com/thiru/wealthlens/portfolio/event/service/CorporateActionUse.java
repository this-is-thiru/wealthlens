package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Whether anything rests on a recorded action (W-655, W-656). Performing it for a broker leaves a row in the ledger of applied actions; a
 * rename and a buyback's sale leave only their copy on the lots and trades; a rename nobody held leaves only the retired code.
 */
@Component
@RequiredArgsConstructor
class CorporateActionUse {

    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final InstrumentService instrumentService;

    boolean isUsed(CorporateActionEntity action) {
        return appliedCorporateActionRepository.existsByCorporateActionId(action.getId())
                || transactionRepository.existsCarryingCorporateAction(action.getId())
                || portfolioRepository.existsCarryingCorporateAction(action.getId())
                || hasRetiredItsCode(action);
    }

    private boolean hasRetiredItsCode(CorporateActionEntity action) {
        return action.getType() == CorporateActionType.NAME_OR_SYMBOL_CHANGE
                && !instrumentService.isOnFile(action.getStockCode()) && instrumentService.isOnFile(action.getToStockCode());
    }
}
