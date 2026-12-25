package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.testsupport.LogCapture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A bonus allotment carries what a bonus is — a quantity, an allotment date and nil cost — and nothing copied from the
 * holding it was computed from (W-291, D-589). Before, the bonus lot kept the first lot's charges, allocated charges,
 * sales and actions, so a sale of bonus shares charged buy charges paid once already; and the bonus transaction kept
 * the first buy's charges and submission identifiers, two of them under unique indexes.
 */
class BonusAllotmentIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("RELIANCE");
    }

    private static final String EMAIL = "bonus-owner@example.com";

    @Autowired
    private CorporateActionService corporateActionService;

    private AssetEntity held;
    private TransactionEntity buy;

    @BeforeEach
    void holdingAndABonus() {
        // A 1:1 bonus on RELIANCE recorded 15 Jan 2024, allotted 17 Jan; 100 held with UPSTOX, bought 10 Jan
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode("RELIANCE");
        bonus.setStockName("Reliance Industries");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setRecordDate(LocalDate.of(2024, 1, 15));
        bonus.setExDate(LocalDate.of(2024, 1, 20));
        bonus.setAllotmentDate(LocalDate.of(2024, 1, 17));
        bonus.setRatio("1:1");
        bonus.setPriority(1);
        corporateActionRepository.save(bonus);

        held = new AssetEntity();
        held.setEmail(EMAIL);
        held.setAccountHolderId(ownHolderId(EMAIL));
        held.setStockCode("RELIANCE");
        held.setStockName("Reliance Industries");
        held.setBrokerName(BrokerName.UPSTOX);
        held.setAssetType(AssetType.EQUITY);
        held.setQuantity(100.0);
        held.setPrice(2500.0);
        held.setTransactionDate(LocalDate.of(2024, 1, 10));
        held.setTransactionType(TransactionType.BUY);

        buy = new TransactionEntity();
        buy.setEmail(EMAIL);
        buy.setAccountHolderId(ownHolderId(EMAIL));
        buy.setStockCode("RELIANCE");
        buy.setStockName("Reliance Industries");
        buy.setBrokerName(BrokerName.UPSTOX);
        buy.setAssetType(AssetType.EQUITY);
        buy.setQuantity(100.0);
        buy.setPrice(2500.0);
        buy.setTransactionType(TransactionType.BUY);
        buy.setTransactionDate(LocalDate.of(2024, 1, 10));
    }

    @Test
    void performPendingCorporateActions_whenTheHoldingCarriesChargesAndASale_allotsABonusCarryingNeither() {
        // Given -- the held lot carries ₹20 + ₹5 misc, ₹8 already allocated, a sale and an earlier action; its buy
        // carries ₹20 and an order id
        held.setBrokerCharges(20);
        held.setMiscCharges(5);
        held.setAllocatedBuyCharges(8);
        held.getSellTransactionIds().add("sell-0");
        held.getCorporateActions().add(new CorporateActionEntity());
        saveAsset(held);
        buy.setBrokerCharges(20);
        buy.setOrderId("order-1");
        saveTransaction(buy);

        // When
        perform();

        // Then -- bonus shares cost nothing and were never ordered: nil charges, no sales, only the bonus as action
        AssetEntity bonusLot = portfolioRepository.findAll().stream()
                .filter(asset -> asset.getCorporateActionType() == CorporateActionType.BONUS).findFirst().orElseThrow();
        assertThat(bonusLot.getQuantity()).isEqualTo(100.0);
        assertCanonical(0.0, bonusLot.getBrokerCharges());
        assertCanonical(0.0, bonusLot.getMiscCharges());
        assertCanonical(0.0, bonusLot.getAllocatedBuyCharges());
        assertEquals(List.of(), bonusLot.getSellTransactionIds());
        assertEquals(List.of(CorporateActionType.BONUS),
                bonusLot.getCorporateActions().stream().map(CorporateActionEntity::getType).toList());
        TransactionEntity bonusBuy = bonusTransaction();
        assertCanonical(0.0, bonusBuy.getBrokerCharges());
        assertNull(bonusBuy.getOrderId());
    }

    @Test
    void performPendingCorporateActions_whenTheFirstBuyCarriedAClientKey_stillAllotsTheBonus() {
        // Given -- the buy was submitted with an idempotency key, a unique sparse index (TransactionEntity:126)
        saveAsset(held);
        buy.setIdempotencyKey("client-key-1");
        saveTransaction(buy);

        // When
        perform();

        // Then -- the bonus is allotted, and its transaction carries no key of its own
        assertNull(bonusTransaction().getIdempotencyKey());
    }

    @Test
    void performPendingCorporateActions_whenTheHeldLotWasCreatedEarlier_recordsTheBonusLotsOwnCreation() {
        // Given -- W-206 C5a: the bonus lot is a JSON copy of the held lot, auditMetadata included, so the held lot's
        // creation is set far back to tell the two apart
        held = saveAsset(held);
        saveTransaction(buy);
        LocalDateTime longAgo = LocalDateTime.of(2020, 1, 1, 0, 0);
        held.getAuditMetadata().setCreatedAt(longAgo);
        saveAsset(held);
        assertEquals(longAgo, portfolioRepository.findById(held.getId()).orElseThrow().getAuditMetadata().getCreatedAt());

        // When
        perform();

        // Then -- the bonus lot was created now, not when the lot it was copied from was
        AssetEntity bonusLot = portfolioRepository.findAll().stream()
                .filter(asset -> asset.getCorporateActionType() == CorporateActionType.BONUS).findFirst().orElseThrow();
        assertNotNull(bonusLot.getAuditMetadata().getCreatedAt());
        assertNotEquals(longAgo, bonusLot.getAuditMetadata().getCreatedAt());
    }

    @Test
    void performPendingCorporateActions_whenRun_logsTheActionsByIdNotAsEntities() {
        // Given -- W-381c: the run log printed each action of the quarter whole, audit columns included
        saveAsset(held);
        saveTransaction(buy);
        String bonusId = corporateActionRepository.findAll().getFirst().getId();

        // When
        List<String> messages;
        try (LogCapture logs = LogCapture.on(CorporateActionService.class)) {
            perform();
            messages = logs.messages();
        }

        // Then
        assertTrue(messages.stream().noneMatch(message -> message.contains("CorporateActionEntity(")), messages.toString());
        assertTrue(messages.stream().anyMatch(message -> message.contains(bonusId)), messages.toString());
    }

    @Test
    void performPendingCorporateActions_whenOneHoldersLotsWereEnteredUnderBothTypes_allotsOnceOnTheirSum() {
        // Given — a 1:2 bonus; the own holder holds 3 shares entered as SELF and 3 as OUTSOURCED at one broker
        CorporateActionEntity bonus = corporateActionRepository.findAll().getFirst();
        bonus.setRatio("1:2");
        corporateActionRepository.save(bonus);
        held.setQuantity(3.0);
        saveAsset(held);
        buy.setQuantity(3.0);
        saveTransaction(buy);
        AssetEntity other = TJsonMapper.copy(held, AssetEntity.class);
        other.setId(null);
        saveAsset(other);
        TransactionEntity otherBuy = TJsonMapper.copy(buy, TransactionEntity.class);
        otherBuy.setId(null);
        saveTransaction(otherBuy);

        // When
        perform();

        // Then — one holder, one demat: 6 × 1 / 2 = 3 in one allotment (two of 3 × 1 / 2 = 1 each, 2 in all, by type)
        List<Double> allotted = portfolioRepository.findAll().stream()
                .filter(asset -> asset.getCorporateActionType() == CorporateActionType.BONUS).map(AssetEntity::getQuantity).toList();
        assertEquals(List.of(3.0), allotted);
    }

    private void perform() {
        corporateActionService.performPendingCorporateActions(EMAIL,
                new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX), false);
    }

    private TransactionEntity bonusTransaction() {
        return transactionRepository.findAll().stream()
                .filter(txn -> txn.getCorporateActionType() == CorporateActionType.BONUS).findFirst().orElseThrow();
    }
}
