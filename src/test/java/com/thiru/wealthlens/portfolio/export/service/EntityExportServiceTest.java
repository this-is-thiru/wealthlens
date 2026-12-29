package com.thiru.wealthlens.portfolio.export.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.importing.service.parser.AssetRequestParser;
import com.thiru.wealthlens.portfolio.importing.service.parser.model.SheetRow;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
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
}
