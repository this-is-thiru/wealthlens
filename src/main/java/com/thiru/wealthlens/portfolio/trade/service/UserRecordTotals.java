package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.RecordCounts;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.trade.dto.UserRecordCounts;
import com.thiru.wealthlens.portfolio.trade.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What {@link UserRecordsErasureService} would delete, counted before a person asks it to (W-745). */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class UserRecordTotals {

    private final RecordCounts recordCounts;

    public UserRecordCounts of(String email) {
        return new UserRecordCounts(
                recordCounts.ofUser(AssetEntity.class, email),
                recordCounts.ofUser(TradeOutcomeEntity.class, email),
                recordCounts.ofUser(TransactionEntity.class, email),
                recordCounts.ofUser(TradeAmendmentEntity.class, email),
                recordCounts.ofUser(ProfitAndLossEntity.class, email),
                recordCounts.ofUser(PendingTradeEntity.class, email),
                recordCounts.ofUser(HeldTradeEntity.class, email),
                recordCounts.ofUser(HoldingCorrectionEntity.class, email),
                recordCounts.ofUser(SecurityMovementEntity.class, email),
                recordCounts.ofUser(CustodyTransferEntity.class, email),
                recordCounts.ofUser(UserChargeEntity.class, email),
                recordCounts.ofUser(ChargeAccountEntity.class, email),
                recordCounts.ofUser(BrokerImportStartEntity.class, email),
                recordCounts.ofUser(CoveredPeriodEntity.class, email),
                recordCounts.ofUser(AppliedCorporateActionEntity.class, email),
                recordCounts.ofUser(LastlyPerformedCorporateAction.class, email),
                recordCounts.ofUser(AccountHolderEntity.class, email));
    }
}
