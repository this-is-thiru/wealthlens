package com.thiru.wealthlens.portfolio.holding.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class HoldingEntryFilterTest {

    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final List<HoldingEntry> ENTRIES = List.of(trade(), movement(), transfer());

    @Test
    void matching_whenNothingIsAsked_keepsEveryEntry() {
        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null))).containsExactly("trade", "movement", "transfer");
    }

    @Test
    void matching_whenABrokerIsAsked_keepsATransferFromOrToIt() {
        // When / Then: the trade is at Zerodha, the movement at Fyers, the transfer goes from Zerodha to Upstox
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.ZERODHA, null, null, null, null, null))).containsExactly("trade", "transfer");
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.UPSTOX, null, null, null, null, null))).containsExactly("transfer");
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.FYERS, null, null, null, null, null))).containsExactly("movement");
    }

    @Test
    void matching_whenAHolderAStockOrAKindIsAsked_keepsItsEntriesAlone() {
        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, "mother", null, null, null, null))).containsExactly("movement");
        assertThat(kept(new HoldingEntryFilter("ACME", null, null, null, null, null, null))).containsExactly("trade", "transfer");
        assertThat(kept(new HoldingEntryFilter(null, null, null, HoldingEntryKind.TRANSFER, null, null, null))).containsExactly("transfer");
        assertThat(kept(new HoldingEntryFilter("ACME", BrokerName.ZERODHA, "self", HoldingEntryKind.TRADE, JAN_1, JAN_1, null)))
                .containsExactly("trade");
    }

    @Test
    void matching_whenAPeriodIsAsked_keepsBothItsEnds() {
        // When / Then: the entries are a day apart, from 1 January
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, JAN_1.plusDays(1), JAN_1.plusDays(2), null)))
                .containsExactly("movement", "transfer");
    }

    @Test
    void matching_whenOnlyOneEndOfThePeriodIsGiven_isRefused() {
        // Given
        HoldingEntryFilter sinceJanuary = new HoldingEntryFilter(null, null, null, null, JAN_1, null, null);

        // When / Then
        assertThatThrownBy(sinceJanuary::matchingEntryFields).isInstanceOf(BadRequestException.class)
                .hasMessage("A date range needs both from and to, or neither");
    }

    private static List<String> kept(HoldingEntryFilter filter) {
        return ENTRIES.stream().filter(filter.matchingEntryFields()).map(HoldingEntry::id).toList();
    }

    private static HoldingEntry trade() {
        TransactionEntity row = new TransactionEntity();
        row.setId("trade");
        row.setStockCode("ACME");
        row.setBrokerName(BrokerName.ZERODHA);
        row.setAccountHolderId("self");
        row.setTransactionDate(JAN_1);
        return new HoldingEntry.Trade(row, Optional.empty());
    }

    private static HoldingEntry movement() {
        SecurityMovementEntity row = new SecurityMovementEntity();
        row.setId("movement");
        row.setStockCode("OTHER");
        row.setBrokerName(BrokerName.FYERS);
        row.setAccountHolderId("mother");
        row.setMovementDate(JAN_1.plusDays(1));
        return new HoldingEntry.Movement(row);
    }

    private static HoldingEntry transfer() {
        CustodyTransferEntity row = new CustodyTransferEntity();
        row.setId("transfer");
        row.setStockCode("ACME");
        row.setFromBroker(BrokerName.ZERODHA);
        row.setToBroker(BrokerName.UPSTOX);
        row.setAccountHolderId("self");
        row.setTransferDate(JAN_1.plusDays(2));
        return new HoldingEntry.Transfer(row);
    }
}
