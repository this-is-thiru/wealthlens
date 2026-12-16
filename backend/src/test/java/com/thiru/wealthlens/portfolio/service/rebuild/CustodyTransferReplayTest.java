package com.thiru.wealthlens.portfolio.service.rebuild;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingEntries.CustodyTransferEntry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Custody transfers in the holding replay: sender debits, receiver credit dates, sale guards and idempotency (W-525b). */
class CustodyTransferReplayTest {

    private static final String EMAIL = "replay@example.com";
    private static final String HOLDER = "holder-1";
    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final LocalDate JAN_15 = LocalDate.of(2025, 1, 15);
    private static final LocalDate FEB_1 = LocalDate.of(2025, 2, 1);
    private static final LocalDate FEB_10 = LocalDate.of(2025, 2, 10);

    @Test
    void replay_whenOutwardTransferAtSender_debitsSourceLotOnTransferDate() {
        // Given — 10 ACME bought at ZERODHA with ₹100 charges, 6 moved to UPSTOX on 1 Feb
        TransactionEntity buy = trade("buy-1", BrokerName.ZERODHA, TransactionType.BUY, 10, 100, JAN_1);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "buy-1", "dest-1", 6, JAN_1, 100, 60), true);
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the sender keeps 4 with the remaining ₹40 broker charge
        assertTrue(replayed.refusedSales().isEmpty());
        AssetEntity source = lotNamed(replayed, "buy-1");
        assertMoney(4.0, source.getQuantity());
        assertMoney(40.0, source.getBrokerCharges());
        assertEquals(JAN_1, source.getTransactionDate());
        assertEquals(1, replayed.lots().size());
    }

    @Test
    void replay_whenInwardTransferAtReceiver_creditsLotWithOriginalAcquisitionDateAndMode() {
        // Given — 4 ACME arrive at UPSTOX on 1 Feb, acquired 1 Jan under a gift mode; sold 2 on 10 Feb
        TransactionEntity sale = trade("sell-1", BrokerName.UPSTOX, TransactionType.SELL, 2, 150, FEB_10);
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId("ca-1");
        action.setType(CorporateActionType.BONUS);
        CustodyTransferLotEntity link = link("t-1", "source-1", "dest-1", 4, JAN_1, 100, 40);
        link.setAllocatedMiscCharges(4);
        link.setAcquisitionMode(AcquisitionMode.GIFT);
        link.getCorporateActions().add(action);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link, false);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — 2 × ₹100 + ₹20 broker share + ₹2 misc share = ₹222 bought, 2 × ₹150 = ₹300 sold, ₹78 net,
        // acquired 1 Jan as GIFT
        assertTrue(replayed.refusedSales().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertRow(row, 2, 20.0, 222.0, 300.0, 78.0);
        assertEquals(JAN_1, row.getBuyDate());
        assertEquals(AcquisitionMode.GIFT, row.getAcquisitionMode());
        AssetEntity destination = lotNamed(replayed, "dest-1");
        assertMoney(2.0, destination.getQuantity());
        assertEquals(JAN_1, destination.getTransactionDate());
        assertEquals(FEB_1, destination.getAvailableFrom());
        assertEquals(List.of("ca-1"), destination.getCorporateActions().stream().map(CorporateActionEntity::getId).toList());
    }

    @Test
    void replay_whenSaleAtReceiverPrecedesCredit_refusesTheSale() {
        // Given — sale on 15 Jan, credit only on 1 Feb
        TransactionEntity sale = trade("sell-1", BrokerName.UPSTOX, TransactionType.SELL, 1, 150, JAN_15);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "source-1", "dest-1", 4, JAN_1, 100, 40), false);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the sale is refused and the credited lot remains open
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertTrue(replayed.rowsBySale().isEmpty());
        assertMoney(4.0, lotNamed(replayed, "dest-1").getQuantity());
    }

    @Test
    void replay_whenSaleAtReceiverFallsOnTransferDate_takesCreditedLot() {
        // Given — sale on the credit day itself
        TransactionEntity sale = trade("sell-1", BrokerName.UPSTOX, TransactionType.SELL, 2, 150, FEB_1);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "source-1", "dest-1", 4, JAN_1, 100, 40), false);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — allowed on the credit day, leaving 2
        assertTrue(replayed.refusedSales().isEmpty());
        assertTrue(replayed.rowsBySale().containsKey("sell-1"));
        assertMoney(2.0, lotNamed(replayed, "dest-1").getQuantity());
    }

    @Test
    void replay_whenSaleAtSenderWouldBreakTheTransfer_refusesTheSale() {
        // Given — 10 bought, 8 sold on 15 Jan, but 6 were transferred on 1 Feb and must be reserved
        TransactionEntity buy = trade("buy-1", BrokerName.ZERODHA, TransactionType.BUY, 10, 100, JAN_1);
        TransactionEntity sale = trade("sell-1", BrokerName.ZERODHA, TransactionType.SELL, 8, 150, JAN_15);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "buy-1", "dest-1", 6, JAN_1, 100, 60), true);
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the sale is refused, leaving only the 4 not transferred
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertTrue(replayed.rowsBySale().isEmpty());
        AssetEntity source = lotNamed(replayed, "buy-1");
        assertMoney(4.0, source.getQuantity());
        assertMoney(40.0, source.getBrokerCharges());
    }

    @Test
    void replay_whenSaleAtSenderLeavesEnoughForTransfer_takesSaleAndTransfer() {
        // Given — 10 bought, 4 sold on 15 Jan, 6 transferred on 1 Feb: the sale leaves exactly the moved quantity
        TransactionEntity buy = trade("buy-1", BrokerName.ZERODHA, TransactionType.BUY, 10, 100, JAN_1);
        TransactionEntity sale = trade("sell-1", BrokerName.ZERODHA, TransactionType.SELL, 4, 150, JAN_15);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "buy-1", "dest-1", 6, JAN_1, 100, 60), true);
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — sale keeps its ₹40 share of the buy charge; the source lot is fully moved out
        assertTrue(replayed.refusedSales().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertMoney(4.0, row.getSellQuantity());
        assertMoney(40.0, row.getBuyBrokerCharges());
        assertMoney(0.0, lotNamed(replayed, "buy-1").getQuantity());
    }

    @Test
    void replay_whenCustodyTransferEntriesAreReplayedTwice_makesTheSameLotsAndRows() {
        // Given
        TransactionEntity sale = trade("sell-1", BrokerName.UPSTOX, TransactionType.SELL, 2, 150, FEB_10);
        CustodyTransferEntry transfer = entry(transfer("t-1", BrokerName.ZERODHA, BrokerName.UPSTOX, FEB_1),
                link("t-1", "source-1", "dest-1", 4, JAN_1, 100, 40), false);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(), List.of(transfer));

        // When
        ReplayedHolding first = HoldingReplay.replay(entries);
        ReplayedHolding second = HoldingReplay.replay(entries);

        // Then
        assertEquals(first.lots(), second.lots());
        assertEquals(first.rowsBySale(), second.rowsBySale());
        assertMoney(2.0, first.lots().getFirst().getQuantity());
    }

    private static AssetEntity lotNamed(ReplayedHolding replayed, String id) {
        return replayed.lots().stream().filter(lot -> id.equals(lot.getId())).findFirst().orElseThrow();
    }

    private static TransactionEntity trade(String id, BrokerName broker, TransactionType side, double quantity, double price,
                                           LocalDate date) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(EMAIL);
        trade.setStockCode("ACME");
        trade.setStockName("Acme Ltd");
        trade.setIsin("INE000A01011");
        trade.setBrokerName(broker);
        trade.setAccountHolderId(HOLDER);
        trade.setAssetType(AssetType.EQUITY);
        trade.setTransactionType(side);
        trade.setQuantity(quantity);
        trade.setPrice(price);
        trade.setBrokerCharges(side == TransactionType.BUY ? 100.0 : 0.0);
        trade.setTransactionDate(date);
        trade.setSegment(TradeSegment.DELIVERY);
        trade.setTradeFlow(TradeFlow.V2);
        return trade;
    }

    private static CustodyTransferEntity transfer(String id, BrokerName from, BrokerName to, LocalDate date) {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId(id);
        transfer.setEmail(EMAIL);
        transfer.setAccountHolderId(HOLDER);
        transfer.setFromBroker(from);
        transfer.setToBroker(to);
        transfer.setAssetType(AssetType.EQUITY);
        transfer.setStockCode("ACME");
        transfer.setStockName("Acme Ltd");
        transfer.setIsin("INE000A01011");
        transfer.setQuantity(6.0);
        transfer.setTransferDate(date);
        transfer.setDpCharge(0.0);
        transfer.setVoided(false);
        return transfer;
    }

    private static CustodyTransferEntry entry(CustodyTransferEntity transfer, CustodyTransferLotEntity link,
                                              boolean outgoing) {
        return new CustodyTransferEntry(transfer, List.of(link), outgoing);
    }

    private static CustodyTransferLotEntity link(String transferId, String sourceId, String destinationId, double quantity,
                                                 LocalDate acquisitionDate, double unitCost, double brokerCharges) {
        CustodyTransferLotEntity link = new CustodyTransferLotEntity();
        link.setId("link-" + destinationId);
        link.setTransferId(transferId);
        link.setSourceLotId(sourceId);
        link.setDestinationLotId(destinationId);
        link.setMovedQuantity(quantity);
        link.setOriginalAcquisitionDate(acquisitionDate);
        link.setUnitCost(unitCost);
        link.setAllocatedBrokerCharges(brokerCharges);
        link.setAllocatedMiscCharges(0);
        link.setBuyChargeBreakup(new LinkedHashMap<>());
        link.setAcquisitionMode(AcquisitionMode.PURCHASE);
        link.setCorporateActions(new ArrayList<>());
        return link;
    }

    private static void assertRow(TradeOutcomeContext row, double quantity, double buyCharge, double buyValue,
                                  double sellValue, double net) {
        assertMoney("quantity", quantity, row.getSellQuantity());
        assertMoney("buy charge", buyCharge, row.getBuyBrokerCharges());
        assertMoney("buy value", buyValue, row.getTotalBuyValue());
        assertMoney("sell value", sellValue, row.getTotalSellValue());
        assertMoney("net", net, row.getNetProfit());
    }
}
