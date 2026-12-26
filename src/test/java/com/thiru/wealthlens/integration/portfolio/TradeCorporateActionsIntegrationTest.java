package com.thiru.wealthlens.integration.portfolio;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.portfolio.trade.service.UserRecordsErasureService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class TradeCorporateActionsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TradeCorporateActions tradeCorporateActions;

    @Autowired
    private UserRecordsErasureService userRecordsErasureService;

    @Test
    void dueActions_whenCaNotPerformed_isDue() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        String stockCode = "SBIN";
        LocalDate txnDate = LocalDate.of(2024, 4, 25);

        CorporateActionEntity ca = createCorporateAction(stockCode, CorporateActionType.BONUS, LocalDate.of(2024, 4, 20));
        corporateActionRepository.save(ca);

        // No lastly performed CA exists

        // When
        boolean result = !tradeCorporateActions.dueActions(userMail, stockCode, txnDate, BrokerName.ZERODHA).isEmpty();

        // Then
        assertTrue(result);
    }

    @Test
    void dueActions_whenCaAlreadyPerformed_isNotDue() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        String stockCode = "SBIN";
        LocalDate txnDate = LocalDate.of(2024, 5, 25);

        CorporateActionEntity ca = createCorporateAction(stockCode, CorporateActionType.BONUS, LocalDate.of(2024, 4, 20));
        corporateActionRepository.save(ca);

        // Performing writes a row in the applied-action ledger (W-540c1)
        saveAppliedAction(email, ca, BrokerName.ZERODHA);

        // When
        boolean result = !tradeCorporateActions.dueActions(userMail, stockCode, txnDate, BrokerName.ZERODHA).isEmpty();

        // Then
        assertFalse(result);
    }

    @Test
    void dueActions_whenPerformedWithItsExDateBeforeItsRecordDate_isNotDue() {
        // Given — a bonus whose ex-date is the day before its record date, already performed (W-381a)
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        String stockCode = "SBIN";
        LocalDate txnDate = LocalDate.of(2024, 5, 25);

        CorporateActionEntity ca = createCorporateAction(stockCode, CorporateActionType.BONUS, LocalDate.of(2024, 4, 20));
        ca.setExDate(LocalDate.of(2024, 4, 19));
        corporateActionRepository.save(ca);
        saveAppliedAction(email, ca, BrokerName.ZERODHA);

        // When
        boolean result = !tradeCorporateActions.dueActions(userMail, stockCode, txnDate, BrokerName.ZERODHA).isEmpty();

        // Then — nothing left to perform, so the trade is not held
        assertFalse(result);
    }

    @Test
    void dueActions_whenNoCaInQuarter_isNotDue() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        String stockCode = "NOTHAVE";
        LocalDate txnDate = LocalDate.of(2024, 5, 15);

        // No corporate actions exist in this quarter

        // When
        boolean result = !tradeCorporateActions.dueActions(userMail, stockCode, txnDate, BrokerName.ZERODHA).isEmpty();

        // Then
        assertFalse(result);
    }

    @Test
    void erase_whenPendingTradesAndAppliedActionsExist_deletesBoth() {
        // Given
        String email = "todelete@example.com";

        pendingTradeRepository.save(createPendingTrade(email, "DELTEST", AssetType.EQUITY, LocalDate.of(2024, 4, 15)));

        CorporateActionEntity ca = corporateActionRepository.save(
                createCorporateAction("DELTEST", CorporateActionType.BONUS, LocalDate.of(2024, 4, 20)));
        saveAppliedAction(email, ca, BrokerName.ZERODHA);
        UserMail userMail = UserMail.from(email);

        // Verify exists before delete
        assertFalse(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                email, PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION).isEmpty());
        assertTrue(appliedCorporateActionRepository.findAll().stream().anyMatch(r -> email.equals(r.getEmail())));

        // When
        userRecordsErasureService.erase(userMail);

        // Then
        assertTrue(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                email, PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION).isEmpty());
        assertFalse(appliedCorporateActionRepository.findAll().stream().anyMatch(r -> email.equals(r.getEmail())));
    }

    // Helper methods

    private AssetRequest createBuyRequest(String email, String stockCode, LocalDate date) {
        AssetRequest request = new AssetRequest();
        request.setEmail(email);
        request.setStockCode(stockCode);
        request.setStockName(stockCode);
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setIsin(isinFor(stockCode));
        request.setPrice(100.0);
        request.setQuantity(10.0);
        request.setTransactionType(TransactionType.BUY);
        request.setAccountHolder("Self");
        request.setAccountHolderId(ownHolderId(email));
        request.setTransactionDate(date);
        request.setBrokerCharges(10.0);
        request.setMiscCharges(5.0);
        return request;
    }

    private CorporateActionEntity createCorporateAction(String stockCode, CorporateActionType type, LocalDate recordDate) {
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode(stockCode);
        ca.setStockName(stockCode);
        ca.setType(type);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(recordDate);
        ca.setExDate(recordDate.plusDays(1));
        ca.setDescription("Test CA");
        ca.setPriority(1);
        return ca;
    }

    private PendingTradeEntity createPendingTrade(String email, String stockCode, AssetType assetType, LocalDate txnDate) {
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setEmail(email);
        pending.setStatus(PendingTradeStatus.PENDING);
        pending.setReasonCode(PendingReasonCode.AWAITING_CORPORATE_ACTION);
        pending.setReason("Waiting for a corporate action to be performed before recording");
        pending.setSource(HeldTradeSource.BY_HAND);
        pending.setTradeFlow(TradeFlow.V2);
        pending.setStockCode(stockCode);
        pending.setStockName(stockCode);
        pending.setAssetType(assetType);
        pending.setTransactionType(TransactionType.BUY);
        pending.setTransactionDate(txnDate);
        pending.setPrice(100.0);
        pending.setQuantity(10.0);
        pending.setBrokerName(BrokerName.ZERODHA);
        pending.setAccountHolderId(ownHolderId(email));
        pending.setAssetRequest(createBuyRequest(email, stockCode, txnDate));
        return pending;
    }
}
