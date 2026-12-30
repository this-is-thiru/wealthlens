package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The reads that let the database leave out what a caller did not ask for, instead of reading a whole account and dropping rows (W-937). */
class NarrowedReadsIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "narrowed@example.com";
    private static final String OTHER = "other-narrowed@example.com";
    private static final LocalDate JUNE_2 = LocalDate.of(2025, 6, 2);

    @Autowired
    private SecurityMovementRepository movements;

    @Autowired
    private CustodyTransferRepository transfers;

    @Test
    void lots_whenNarrowed_areTheHoldersHeldOnesOrOneHoldings() {
        // Given
        lot(EMAIL, "asha", "INFY", BrokerName.ZERODHA, 10);
        lot(EMAIL, "asha", "INFY", BrokerName.UPSTOX, 4);
        lot(EMAIL, "asha", "SOLD", BrokerName.ZERODHA, 0);
        lot(EMAIL, "ravi", "INFY", BrokerName.ZERODHA, 7);
        lot(OTHER, "asha", "INFY", BrokerName.ZERODHA, 3);

        // When / Then
        assertThat(portfolioRepository.findHeld(EMAIL, "asha")).extracting(AssetEntity::getQuantity).containsExactly(10.0, 4.0);
        assertThat(portfolioRepository.findHeldAt(EMAIL, BrokerName.ZERODHA, "asha")).extracting(AssetEntity::getQuantity).containsExactly(10.0);
        assertThat(portfolioRepository.findByEmailAndAccountHolderId(EMAIL, "asha")).extracting(AssetEntity::getQuantity)
                .containsExactly(10.0, 4.0, 0.0);
        assertThat(portfolioRepository.findByHolding(EMAIL, "INFY", BrokerName.ZERODHA, "asha")).extracting(AssetEntity::getQuantity)
                .containsExactly(10.0);
    }

    @Test
    void marketSales_whenNarrowed_keepBothEndsAndLeaveOutPropertyAndOtherPeople() {
        // Given
        sale(EMAIL, "asha", "EARLY", AssetType.EQUITY, JUNE_2.minusDays(1));
        sale(EMAIL, "asha", "FIRST", AssetType.EQUITY, JUNE_2);
        sale(EMAIL, "ravi", "LAST", AssetType.EQUITY, JUNE_2.plusDays(5));
        sale(EMAIL, "asha", "LATE", AssetType.EQUITY, JUNE_2.plusDays(6));
        sale(EMAIL, "asha", "PLOT", AssetType.LAND_OR_BUILDING, JUNE_2);
        sale(OTHER, "asha", "THEIRS", AssetType.EQUITY, JUNE_2);

        // When / Then
        assertThat(tradeOutcomeRepository.findMarketSales(EMAIL, null, null, null)).extracting(TradeOutcomeEntity::getStockCode)
                .containsExactlyInAnyOrder("EARLY", "FIRST", "LAST", "LATE");
        assertThat(tradeOutcomeRepository.findMarketSales(EMAIL, null, JUNE_2, JUNE_2.plusDays(5))).extracting(TradeOutcomeEntity::getStockCode)
                .containsExactlyInAnyOrder("FIRST", "LAST");
        assertThat(tradeOutcomeRepository.findMarketSales(EMAIL, "ravi", null, null)).extracting(TradeOutcomeEntity::getStockCode)
                .containsExactly("LAST");
    }

    @Test
    void laterSale_whenAsked_countsTheDayItselfAndOnlyThatHolding() {
        // Given
        sale(EMAIL, "asha", "INFY", AssetType.EQUITY, JUNE_2);

        // When / Then
        assertThat(soldSince("INFY", BrokerName.ZERODHA, "asha", JUNE_2)).isTrue();
        assertThat(soldSince("INFY", BrokerName.ZERODHA, "asha", JUNE_2.plusDays(1))).isFalse();
        assertThat(soldSince("INFY", BrokerName.UPSTOX, "asha", JUNE_2)).isFalse();
        assertThat(soldSince("INFY", BrokerName.ZERODHA, "ravi", JUNE_2)).isFalse();
        assertThat(soldSince("TCS", BrokerName.ZERODHA, "asha", JUNE_2)).isFalse();
    }

    @Test
    void movements_whenNarrowed_areThoseOfEachFactGivenNewestFirst() {
        // Given
        movement(EMAIL, "m-1", "asha", BrokerName.ZERODHA, "INFY", MovementReasonCode.IPO_CREDIT, JUNE_2);
        movement(EMAIL, "m-2", "asha", BrokerName.UPSTOX, "INFY", MovementReasonCode.ESOP_CREDIT, JUNE_2);
        movement(EMAIL, "m-3", "ravi", BrokerName.ZERODHA, "TCS", MovementReasonCode.IPO_CREDIT, JUNE_2.plusDays(1));
        movement(OTHER, "m-4", "asha", BrokerName.ZERODHA, "INFY", MovementReasonCode.IPO_CREDIT, JUNE_2);

        // When / Then
        assertThat(movements.findNarrowed(EMAIL, null, null, null, null)).extracting(SecurityMovementEntity::getId)
                .containsExactly("m-3", "m-2", "m-1");
        assertThat(movements.findNarrowed(EMAIL, "ravi", null, null, null)).extracting(SecurityMovementEntity::getId).containsExactly("m-3");
        assertThat(movements.findNarrowed(EMAIL, null, BrokerName.UPSTOX, null, null)).extracting(SecurityMovementEntity::getId)
                .containsExactly("m-2");
        assertThat(movements.findNarrowed(EMAIL, null, null, "TCS", null)).extracting(SecurityMovementEntity::getId).containsExactly("m-3");
        assertThat(movements.findNarrowed(EMAIL, "asha", null, null, MovementReasonCode.IPO_CREDIT)).extracting(SecurityMovementEntity::getId)
                .containsExactly("m-1");
    }

    @Test
    void gifts_whenAskedByHolderAndYear_areThatHoldersLiveOnesWithTheirCredits() {
        // Given
        gift("gift", "asha", MovementReasonCode.GIFT, JUNE_2, false);
        gift("family", "asha", MovementReasonCode.FAMILY_TRANSFER, JUNE_2.plusDays(5), false);
        gift("late", "asha", MovementReasonCode.GIFT, JUNE_2.plusDays(6), false);
        gift("voided", "asha", MovementReasonCode.GIFT, JUNE_2, true);
        gift("ravis", "ravi", MovementReasonCode.GIFT, JUNE_2, false);
        movement(EMAIL, "allotted", "asha", BrokerName.ZERODHA, "INFY", MovementReasonCode.IPO_CREDIT, JUNE_2);

        // When / Then
        assertThat(movements.findGiftsMade(EMAIL, "asha", JUNE_2, JUNE_2.plusDays(5))).extracting(SecurityMovementEntity::getId)
                .containsExactlyInAnyOrder("gift", "family");
        assertThat(movements.findByEmailAndCounterpartyMovementIdInAndDirectionAndVoidedFalse(EMAIL, List.of("gift", "voided"),
                MovementDirection.CREDIT)).extracting(SecurityMovementEntity::getId).containsExactly("gift-received");
        assertThat(movements.findByEmailAndIdInAndVoidedFalse(EMAIL, List.of("allotted", "voided"))).extracting(SecurityMovementEntity::getId)
                .containsExactly("allotted");
    }

    /** The giver's side and the receiver's, which names it. */
    private void gift(String id, String holderId, MovementReasonCode reason, LocalDate day, boolean voided) {
        movement(EMAIL, id, holderId, BrokerName.ZERODHA, "INFY", reason, day);
        SecurityMovementEntity given = movements.findById(id).orElseThrow();
        given.setDirection(MovementDirection.DEBIT);
        given.setVoided(voided);
        movements.save(given);
        movement(EMAIL, id + "-received", "meera", BrokerName.ZERODHA, "INFY", reason, day);
        SecurityMovementEntity received = movements.findById(id + "-received").orElseThrow();
        received.setCounterpartyMovementId(id);
        received.setVoided(voided);
        movements.save(received);
    }

    @Test
    void transfers_whenNarrowed_areThoseOfEachFactGivenNewestFirst() {
        // Given
        transfer(EMAIL, "t-1", "asha", "INFY", JUNE_2, false);
        transfer(EMAIL, "t-2", "ravi", "INFY", JUNE_2.plusDays(1), false);
        transfer(EMAIL, "t-3", "asha", "TCS", JUNE_2, true);
        transfer(OTHER, "t-4", "asha", "INFY", JUNE_2, false);

        // When / Then
        assertThat(transfers.findNarrowed(EMAIL, null, null, false)).extracting(CustodyTransferEntity::getId).containsExactly("t-2", "t-1");
        assertThat(transfers.findNarrowed(EMAIL, null, null, true)).extracting(CustodyTransferEntity::getId).containsExactly("t-2", "t-3", "t-1");
        assertThat(transfers.findNarrowed(EMAIL, "asha", "INFY", true)).extracting(CustodyTransferEntity::getId).containsExactly("t-1");
    }

    private boolean soldSince(String stock, BrokerName broker, String holderId, LocalDate day) {
        return tradeOutcomeRepository.existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndSellDateGreaterThanEqual(
                EMAIL, stock, broker, holderId, day);
    }

    private void lot(String email, String holderId, String stock, BrokerName broker, double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(email);
        lot.setAccountHolderId(holderId);
        lot.setStockCode(stock);
        lot.setStockName(stock);
        lot.setBrokerName(broker);
        lot.setAssetType(AssetType.EQUITY);
        lot.setPrice(100.0);
        lot.setQuantity(quantity);
        lot.setTransactionDate(JUNE_2);
        saveAsset(lot);
    }

    private void sale(String email, String holderId, String stock, AssetType assetType, LocalDate soldOn) {
        TradeOutcomeEntity sale = new TradeOutcomeEntity();
        sale.setEmail(email);
        sale.setAccountHolderId(holderId);
        sale.setStockCode(stock);
        sale.setBrokerName(BrokerName.ZERODHA);
        sale.setAssetType(assetType);
        sale.setBuyDate(JUNE_2.minusYears(1));
        sale.setSellDate(soldOn);
        saveTradeOutcome(sale);
    }

    private void movement(String email, String id, String holderId, BrokerName broker, String stock, MovementReasonCode reason, LocalDate day) {
        registerIsins(stock);
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(email);
        movement.setAccountHolderId(holderId);
        movement.setBrokerName(broker);
        movement.setAssetType(AssetType.EQUITY);
        movement.setStockCode(stock);
        movement.setIsin(isinFor(stock));
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(reason);
        movement.setQuantity(1);
        movement.setMovementDate(day);
        movements.save(movement);
    }

    private void transfer(String email, String id, String holderId, String stock, LocalDate day, boolean voided) {
        registerIsins(stock);
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId(id);
        transfer.setEmail(email);
        transfer.setAccountHolderId(holderId);
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        transfer.setAssetType(AssetType.EQUITY);
        transfer.setStockCode(stock);
        transfer.setQuantity(1);
        transfer.setTransferDate(day);
        transfer.setVoided(voided);
        transfers.save(transfer);
    }
}
