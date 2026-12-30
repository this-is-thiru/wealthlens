package com.thiru.wealthlens.portfolio.export.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.thiru.wealthlens.portfolio.export.dto.EntityExportRequest;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.importing.service.parser.AssetRequestParser;
import com.thiru.wealthlens.portfolio.importing.service.parser.model.SheetRow;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.ExportRefusal;
import com.thiru.wealthlens.shared.dto.ExportRefusal.Reason;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockMultipartFile;

@Tag("unit")
class EntityExportServiceTest {

    // 04:30 UTC is 10:00 in Asia/Kolkata (UTC+05:30).
    private final Clock clock = Clock.fixed(Instant.parse("2026-06-10T04:30:00Z"), ZoneId.of("Asia/Kolkata"));

    private final EntityExportService service = new EntityExportService(mock(Environment.class),
            mock(PortfolioQueryService.class), mock(TransactionService.class), mock(HoldingLedger.class), clock);

    @Test
    void template_whenReadBackByTheUpload_givesItsSampleTradeWithTheOrderColumns() throws IOException {
        // Given
        byte[] template = service.template().content().getInputStream().readAllBytes();
        MockMultipartFile upload = new MockMultipartFile("file", "transactions-template.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", template);

        // When
        List<SheetRow<AssetRequest>> trades = new AssetRequestParser("Q1").parse(upload);

        // Then
        assertThat(trades).hasSize(1);
        AssetRequest trade = trades.getFirst().request();
        assertThat(trade.getStockCode()).isEqualTo("STOCK_CODE");
        assertThat(trade.getOrderId()).isEqualTo("ORDER_ID");
        assertThat(trade.getOrderExecutionDateTime()).isEqualTo(LocalDateTime.of(2026, 6, 10, 10, 0, 0));
        assertThat(trade.getTimezoneId()).isEqualTo("Asia/Kolkata");
    }

    @Test
    void export_whenTheListIsMissingOrUnknown_givesTheListsThereAre() {
        // Given
        List<String> lists = List.of("assets", "transactions", "holding-entries", "transactions-template");

        // When / Then
        assertThat(refusalOf(null, List.of(), List.of())).isEqualTo(new ExportRefusal(Reason.LIST_MISSING, List.of(), lists));
        assertThat(refusalOf("shares", List.of(), List.of())).isEqualTo(new ExportRefusal(Reason.LIST_NOT_KNOWN, List.of("shares"), lists));
    }

    @Test
    void export_whenAColumnIsUnknown_givesItAndTheColumnsThereAre() {
        // When
        ExportRefusal refusal = (ExportRefusal) refusalOf("transactions-template", List.of("stockCode", "colour"), List.of());

        // Then
        assertThat(refusal.reason()).isEqualTo(Reason.COLUMN_NOT_KNOWN);
        assertThat(refusal.unknown()).containsExactly("colour");
        assertThat(refusal.accepted()).contains("stockCode").doesNotContain("colour");
    }

    @Test
    void export_whenHoldingEntriesAreFiltered_saysTheyTakeNoFilters() {
        // When / Then
        assertThat(refusalOf("holding-entries", List.of(), List.of(new QueryFilter())))
                .isEqualTo(new ExportRefusal(Reason.FILTERS_NOT_TAKEN, List.of(), List.of()));
    }

    private Object refusalOf(String list, List<String> columns, List<QueryFilter> filters) {
        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName(list);
        request.setSelectedColumns(columns);
        request.setQueryFilters(filters);
        return RefusalFacts.of(() -> service.export(UserMail.from("owner@example.com"), request));
    }

    @Test
    void export_whenAnotherListIsNarrowedByWordsOrKind_saysItTakesNeither() {
        // Given
        EntityExportRequest words = new EntityExportRequest();
        words.setEntityName("transactions");
        words.setSearch("infosys");
        EntityExportRequest kind = new EntityExportRequest();
        kind.setEntityName("holding-entries");
        kind.setInstrumentKind(InstrumentKind.COMPANY_SHARE);

        // When / Then
        for (EntityExportRequest request : List.of(words, kind)) {
            assertThat((Object) RefusalFacts.of(() -> service.export(UserMail.from("owner@example.com"), request)))
                    .isEqualTo(new ExportRefusal(Reason.FILTERS_NOT_TAKEN, List.of(), List.of()));
        }
    }
}
