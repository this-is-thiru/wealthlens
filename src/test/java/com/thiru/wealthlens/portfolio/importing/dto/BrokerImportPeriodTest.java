package com.thiru.wealthlens.portfolio.importing.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BrokerImportPeriodTest {

    @Test
    void merge_whenFilesAreAdjacent_returnsOneIslandAndNoGap() {
        // Given
        Range first = range("2024-04-01", "2024-09-30");
        Range second = range("2024-10-01", "2025-03-31");

        // When
        CoverageTimeline timeline = CoverageTimeline.merge(List.of(second, first));

        // Then
        assertThat(timeline.gaps()).isEmpty();
        assertThat(timeline.islands()).containsExactly(range("2024-04-01", "2025-03-31"));
    }

    @Test
    void merge_whenFilesOverlapOrLeaveAGap_returnsInclusiveIslandsAndGap() {
        // Given
        Range first = range("2024-04-01", "2025-03-31");
        Range overlap = range("2024-05-01", "2024-06-01");
        Range last = range("2025-06-01", "2025-09-30");

        // When
        CoverageTimeline timeline = CoverageTimeline.merge(List.of(last, overlap, first));

        // Then
        assertThat(timeline.islands()).containsExactly(first, last);
        assertThat(timeline.gaps()).containsExactly(range("2025-04-01", "2025-05-31"));
    }

    @Test
    void resolve_whenBoundsAreOmitted_usesTheEarliestAndLatestFileDates() {
        // Given
        BrokerTradebook book = new BrokerTradebook(List.of(trade(17, "2024-05-29"), trade(18, "2024-05-04")),
                List.of(credit(16, "2024-05-03")));

        // When and then
        assertThat(new BrokerImportPeriod(null, null).resolve(book)).contains(
                new BrokerImportPeriod.Resolved(range("2024-05-03", "2024-05-29"), Source.ROWS));
    }

    @Test
    void resolve_whenRowsFallOutsideTheStatedRange_namesTheFirstFileRow() {
        // Given
        BrokerTradebook book = new BrokerTradebook(List.of(trade(17, "2024-06-01")), List.of(credit(16, "2024-04-30")));
        BrokerImportPeriod stated = new BrokerImportPeriod(LocalDate.parse("2024-05-01"), LocalDate.parse("2024-05-31"));

        // When and then
        assertThatThrownBy(() -> stated.resolve(book)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Row 16, Trade Date: 2024-04-30");
    }

    @Test
    void resolve_whenStatedFileHasNoRows_keepsTheStatedRange() {
        // Given
        Range range = range("2024-05-01", "2024-05-31");

        // When and then
        assertThat(new BrokerImportPeriod(range.coversFrom(), range.coversTo()).resolve(new BrokerTradebook(List.of(), List.of())))
                .contains(new BrokerImportPeriod.Resolved(range, Source.STATED));
    }

    @Test
    void resolve_whenNoRowsOrBoundsExist_hasNoPeriodToRecord() {
        // Given
        BrokerTradebook empty = new BrokerTradebook(List.of(), List.of());

        // When and then
        assertThat(new BrokerImportPeriod(null, null).resolve(empty)).isEmpty();
    }

    @Test
    void resolve_whenBoundsArePartialOrReversed_refusesThePeriod() {
        // Given
        BrokerTradebook empty = new BrokerTradebook(List.of(), List.of());
        LocalDate first = LocalDate.parse("2024-05-01");
        LocalDate last = LocalDate.parse("2024-05-31");

        // When and then
        assertThatThrownBy(() -> new BrokerImportPeriod(first, null).resolve(empty)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("coversFrom and coversTo");
        assertThatThrownBy(() -> new BrokerImportPeriod(last, first).resolve(empty)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("coversFrom is after coversTo");
    }

    private static Range range(String from, String to) {
        return new Range(LocalDate.parse(from), LocalDate.parse(to));
    }

    private static BrokerTrade trade(int row, String date) {
        LocalDate day = LocalDate.parse(date);
        return new BrokerTrade(row, "ACME", InstrumentAliasKind.ISIN, "INE000A01011", day, "NSE", AssetType.EQUITY,
                TransactionType.BUY, 1, 100, "order", day.atStartOfDay(), null, TradeNature.DELIVERY, null,
                TradeSettlement.NETTED);
    }

    private static BrokerCredit credit(int row, String date) {
        return new BrokerCredit(row, "ACME", InstrumentAliasKind.BROKER_SYMBOL, "ACME",
                LocalDate.parse(date), 1, 100, MovementReasonCode.IPO_CREDIT, AssetType.EQUITY);
    }

    @Test
    void resolve_whenThePeriodIsRefused_saysWhyWithTheRowAndItsDay() {
        // Given
        LocalDate first = LocalDate.parse("2024-05-01");
        LocalDate last = LocalDate.parse("2024-05-31");
        BrokerTradebook book = new BrokerTradebook(List.of(trade(17, "2024-06-01")), List.of());

        // When and then
        assertThat(RefusalFacts.of(() -> new BrokerImportPeriod(first, last).resolve(book))).isEqualTo(
                new ImportRefusal(ImportRefusal.Reason.TRADE_OUTSIDE_PERIOD, Optional.of(17), Optional.empty(),
                        Optional.of(LocalDate.parse("2024-06-01")), List.of()));
        assertThat(RefusalFacts.of(() -> new BrokerImportPeriod(first, null).resolve(book)))
                .extracting(facts -> ((ImportRefusal) facts).reason()).isEqualTo(ImportRefusal.Reason.PERIOD_NOT_VALID);
        assertThat(RefusalFacts.of(() -> new BrokerImportPeriod(last, first).resolve(book)))
                .extracting(facts -> ((ImportRefusal) facts).reason()).isEqualTo(ImportRefusal.Reason.PERIOD_NOT_VALID);
    }
}
