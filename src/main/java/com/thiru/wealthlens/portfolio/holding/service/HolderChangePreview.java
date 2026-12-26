package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMergeEffect;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolderResetResponse;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What resetting one broker of an account holder (W-745), or merging two holders (W-746), would do: the change itself, run in a
 * transaction that is always rolled back, as {@link EntryPreview} does. One that would be refused is refused here in the same words.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class HolderChangePreview {

    private final AccountHolders accountHolders;
    private final BrokerHolderResetService brokerHolderResetService;
    private final RecordCounts recordCounts;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    /** The counts a reset would answer; the holder's name, which a reset asks for as its confirmation, is not needed to look. */
    public BrokerHolderResetResponse ofReset(String email, String holderId, BrokerName broker) {
        return undone(() -> {
            String name = accountHolders.resolve(email, Optional.of(holderId)).getName();
            return brokerHolderResetService.reset(email, holderId, broker, name);
        });
    }

    public AccountHolderMergeEffect ofMerge(String email, String holderId, String intoId) {
        return undone(() -> {
            AccountHolderEntity merged = accountHolders.resolve(email, Optional.of(holderId));
            AccountHolderMergeEffect effect = new AccountHolderMergeEffect(merged.getId(), intoId, moved(email, merged.getId()),
                    leftBehind(email, merged.getId()));
            accountHolders.merge(email, holderId, intoId);
            entityManager.flush();
            return effect;
        });
    }

    private <T> T undone(Supplier<T> change) {
        T effect = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            return change.get();
        });
        log.info("The change to an account holder's records was a preview; nothing of it was kept");
        return effect;
    }

    private AccountHolderMergeEffect.Moved moved(String email, String holderId) {
        return new AccountHolderMergeEffect.Moved(
                recordCounts.ofHolder(AssetEntity.class, email, holderId),
                recordCounts.ofHolder(TransactionEntity.class, email, holderId),
                recordCounts.ofHolder(TradeOutcomeEntity.class, email, holderId),
                recordCounts.ofHolder(PendingTradeEntity.class, email, holderId),
                recordCounts.ofHolder(CoveredPeriodEntity.class, email, holderId),
                recordCounts.ofHolder(BrokerImportStartEntity.class, email, holderId),
                recordCounts.ofHolder(SecurityMovementEntity.class, email, holderId),
                recordCounts.ofHolder(CustodyTransferEntity.class, email, holderId),
                recordCounts.ofHolder(AppliedCorporateActionEntity.class, email, holderId),
                recordCounts.ofHolder(UserChargeEntity.class, email, holderId),
                recordCounts.ofHolder(ChargeAccountEntity.class, email, holderId));
    }

    private AccountHolderMergeEffect.LeftBehind leftBehind(String email, String holderId) {
        return new AccountHolderMergeEffect.LeftBehind(
                recordCounts.ofHolder(ProfitAndLossEntity.class, email, holderId),
                recordCounts.ofHolder(HeldTradeEntity.class, email, holderId),
                recordCounts.ofHolder(HoldingCorrectionEntity.class, email, holderId));
    }
}
