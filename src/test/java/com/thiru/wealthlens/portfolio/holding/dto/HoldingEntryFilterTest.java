package com.thiru.wealthlens.portfolio.holding.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class HoldingEntryFilterTest {

    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final List<HoldingEntry> ENTRIES = List.of(trade(), movement(), transfer());

    @Test
    void matching_whenNothingIsAsked_keepsEveryEntry() {
        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null, null, null, null))).containsExactly("trade", "movement", "transfer");
    }

    @Test
    void matching_whenABrokerIsAsked_keepsATransferFromOrToIt() {
        // When / Then: the trade is at Zerodha, the movement at Fyers, the transfer goes from Zerodha to Upstox
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.ZERODHA, null, null, null, null, null, null, null, null))).containsExactly("trade", "transfer");
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.UPSTOX, null, null, null, null, null, null, null, null))).containsExactly("transfer");
        assertThat(kept(new HoldingEntryFilter(null, BrokerName.FYERS, null, null, null, null, null, null, null, null))).containsExactly("movement");
    }

    @Test
    void matching_whenAHolderAStockOrAKindIsAsked_keepsItsEntriesAlone() {
        // When / Then
        assertThat(kept(new HoldingEntryFilter(null, null, "mother", null, null, null, null, null, null, null))).containsExactly("movement");
        assertThat(kept(new HoldingEntryFilter("ACME", null, null, null, null, null, null, null, null, null))).containsExactly("trade", "transfer");
        assertThat(kept(new HoldingEntryFilter(null, null, null, HoldingEntryKind.TRANSFER, null, null, null, null, null, null))).containsExactly("transfer");
        assertThat(kept(new HoldingEntryFilter("ACME", BrokerName.ZERODHA, "self", HoldingEntryKind.TRADE, JAN_1, JAN_1, null, null, null, null)))
                .containsExactly("trade");
    }

    @Test
    void matching_whenAPeriodIsAsked_keepsBothItsEnds() {
        // When / Then: the entries are a day apart, from 1 January
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, JAN_1.plusDays(1), JAN_1.plusDays(2), null, null, null, null)))
                .containsExactly("movement", "transfer");
    }

    @Test
    void matching_whenOnlyOneEndOfThePeriodIsGiven_isRefused() {
        // Given
        HoldingEntryFilter sinceJanuary = new HoldingEntryFilter(null, null, null, null, JAN_1, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(sinceJanuary::matchingEntryFields).isInstanceOf(BadRequestException.class)
                .hasMessage("A date range needs both from and to, or neither");
    }

    @Test
    void matching_whenTextIsTyped_keepsTheStocksWhoseCodeOrNameHoldsEveryWord() {
        // When / Then: ACME is "Acme Paints Ltd", OTHER has no name on file
        assertThat(kept(searching("  PAINT acm "))).containsExactly("trade", "transfer");
        assertThat(kept(searching("oth"))).containsExactly("movement");
        assertThat(kept(searching("paint other"))).isEmpty();
        assertThat(kept(searching(" "))).hasSize(3);
    }

    @Test
    void matching_whenASideIsAsked_keepsTradesOfThatSideAlone() {
        // When / Then: the one trade is a buy; the movement and the transfer have no side
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null, null, TransactionType.BUY, null)))
                .containsExactly("trade");
        assertThat(kept(new HoldingEntryFilter(null, null, null, null, null, null, null, null, TransactionType.SELL, null))).isEmpty();
    }

    @Test
    void matching_whenCorporateActionsAreAsked_tellsTheirTradesFromEveryOtherEntry() {
        // Given
        TransactionEntity bonus = new TransactionEntity();
        bonus.setId("bonus");
        bonus.setTransactionType(TransactionType.BUY);
        bonus.setCorporateActionType(CorporateActionType.BONUS);
        List<HoldingEntry> entries = Stream.concat(ENTRIES.stream(), Stream.of(new HoldingEntry.Trade(bonus, Optional.empty()))).toList();

        // When / Then
        assertThat(entries.stream().filter(made(true).matchingEntryFields()).map(HoldingEntry::id)).containsExactly("bonus");
        assertThat(entries.stream().filter(made(false).matchingEntryFields()).map(HoldingEntry::id))
                .containsExactly("trade", "movement", "transfer");
    }

    private static HoldingEntryFilter searching(String text) {
        return new HoldingEntryFilter(null, null, null, null, null, null, null, text, null, null);
    }

    private static HoldingEntryFilter made(boolean fromCorporateAction) {
        return new HoldingEntryFilter(null, null, null, null, null, null, null, null, null, fromCorporateAction);
    }

    private static List<String> kept(HoldingEntryFilter filter) {
        return ENTRIES.stream().filter(filter.matchingEntryFields()).map(HoldingEntry::id).toList();
    }

    private static HoldingEntry trade() {
        TransactionEntity row = new TransactionEntity();
        row.setId("trade");
        row.setStockCode("ACME");
        row.setStockName("Acme Paints Ltd");
        row.setTransactionType(TransactionType.BUY);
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
        row.setStockName("Acme Paints Ltd");
        row.setFromBroker(BrokerName.ZERODHA);
        row.setToBroker(BrokerName.UPSTOX);
        row.setAccountHolderId("self");
        row.setTransferDate(JAN_1.plusDays(2));
        return new HoldingEntry.Transfer(row);
    }
}
