package com.thiru.wealthlens.portfolio.export.service;

import com.thiru.wealthlens.portfolio.export.dto.EntityExportRequest;
import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.StockWords;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.ExportRefusal;
import com.thiru.wealthlens.shared.dto.ExportRefusal.Reason;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import com.thiru.wealthlens.shared.web.FileStream;
import com.thiru.wealthlens.shared.web.FileType;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Component;

/**
 * The selective downloads behind {@code POST /api/v1/me/portfolio/stocks/download}.
 *
 * <p>This was three processor classes over an abstract base, each pairing a filename with an
 * entity fetch and a writer. With the writers gone the base class had nothing left to abstract, so
 * the three are the three branches below.
 */
@Component
@RequiredArgsConstructor
public class EntityExportService {

    private static final List<String> LISTS = List.of("assets", "transactions", "holding-entries", "transactions-template");
    private static final String ENV_UAT = "uat";
    private static final String ENV_PROD = "prod";
    private static final String FILE_NAME_DATE_FORMAT = "dd-MMMM-yyyy--hh-mm-ss-a";

    private final Environment env;
    private final PortfolioQueryService portfolioQueryService;
    private final TransactionService transactionService;
    private final HoldingLedger holdingLedger;
    private final Clock clock;

    public FileStream export(UserMail userMail, EntityExportRequest exportRequest) {
        String entityName = exportRequest.getEntityName();
        List<String> columns = exportRequest.getSelectedColumns();
        if (entityName == null) {
            throw ExportRefusal.of(Reason.LIST_MISSING, List.of(), LISTS, "Name the entity to export: one of " + String.join(", ", LISTS));
        }

        if (LISTS.contains(entityName) && !"assets".equals(entityName) && (exportRequest.getSearch() != null || exportRequest.getInstrumentKind() != null)) {
            throw ExportRefusal.of(Reason.FILTERS_NOT_TAKEN, List.of(), List.of(), "search and instrumentKind narrow assets alone; leave them out for " + entityName);
        }

        return switch (entityName) {
            case "assets" -> stream("portfolio-", PortfolioExcelExporter.assets(
                    holdings(userMail, exportRequest), columns, false));
            case "transactions" -> stream("transaction-", PortfolioExcelExporter.transactions(
                    transactionService.exportedTransactions(userMail, exportRequest.getQueryFilters()), columns));
            case "holding-entries" -> stream("holding-entries-", holdingEntries(userMail, exportRequest));
            case "transactions-template" -> template(columns);
            default -> throw ExportRefusal.of(Reason.LIST_NOT_KNOWN, List.of(entityName), LISTS, "Invalid entity name: " + entityName
                    + ". Expected one of " + String.join(", ", LISTS));
        };
    }

    /** The holdings as the page lists them, so the file holds what the same words and kind leave on screen (W-932). */
    private List<AssetResponse> holdings(UserMail userMail, EntityExportRequest request) {
        StockWords words = new StockWords(request.getSearch());
        return portfolioQueryService.getExportEntities(userMail, request.getQueryFilters()).stream()
                .filter(holding -> words.areIn(holding.getStockCode(), holding.getStockName()))
                .filter(holding -> request.getInstrumentKind() == null || request.getInstrumentKind() == holding.getInstrumentKind()).toList();
    }

    /** The entries the filter keeps, oldest first, in every column (W-713). */
    public FileStream holdingEntries(UserMail userMail, HoldingEntryFilter filter) {
        return stream("holding-entries-", PortfolioExcelExporter.holdingEntries(holdingLedger.entriesOf(userMail.getEmail(), filter).stream()
                .map(entry -> HoldingEntryResponse.from(entry, Optional.empty())).toList(), List.of()));
    }

    private ByteArrayInputStream holdingEntries(UserMail userMail, EntityExportRequest exportRequest) {
        if (exportRequest.getQueryFilters() != null && !exportRequest.getQueryFilters().isEmpty()) {
            throw ExportRefusal.of(Reason.FILTERS_NOT_TAKEN, List.of(), List.of(), "holding-entries is exported whole: it takes no queryFilters; for some of them, use GET /api/v1/me/portfolio/holding-entries/download");
        }
        return PortfolioExcelExporter.holdingEntries(
                holdingLedger.entriesOf(userMail.getEmail()).stream().map(entry -> HoldingEntryResponse.from(entry, Optional.empty())).toList(),
                exportRequest.getSelectedColumns());
    }

    /**
     * A dated filename, prefixed outside production. Dated in the business zone (the clock's, D-958): the name is read by a
     * person, not stored.
     *
     * <p>The prefix exists so a spreadsheet pulled from a test environment is identifiable as one
     * once it is sitting in somebody's downloads folder beside the real thing.
     */
    private FileStream stream(String namePrefix, ByteArrayInputStream workbook) {
        boolean isProdEnv = Set.of(env.getActiveProfiles()).contains(ENV_PROD);
        String fileName = (isProdEnv ? namePrefix : ENV_UAT + "-" + namePrefix)
                + TLocalDateTime.format(LocalDateTime.now(clock), FILE_NAME_DATE_FORMAT)
                + FileType.XLSX.getExtension();
        return new FileStream(fileName, new InputStreamResource(workbook), FileType.XLSX);
    }

    /** The upload form, the same for everyone: it holds no one's data, so it needs no caller. */
    public FileStream template() {
        return template(List.of());
    }

    // The template's name is fixed: it is a blank form, not a dated extract of anything, and a timestamped one
    // re-downloaded looks like a different document.
    private FileStream template(List<String> columns) {
        return new FileStream("transactions-template" + FileType.XLSX.getExtension(),
                new InputStreamResource(PortfolioExcelExporter.transactionTemplate(List.of(templateRow()), columns)),
                FileType.XLSX);
    }

    /** One filled row, so the template shows the shape of every column rather than only its name. */
    private TransactionEntity templateRow() {
        TransactionEntity transaction = new TransactionEntity();
        transaction.setStockCode("STOCK_CODE");
        transaction.setStockName("Stock Name");
        transaction.setIsin("INE000A01011");
        transaction.setExchangeName("NSE");
        transaction.setBrokerName(BrokerName.ZERODHA);
        transaction.setSegment(TradeSegment.DELIVERY);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setMaturityDate(LocalDate.now(clock));
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setPrice(0.0);
        transaction.setQuantity(0.0);
        transaction.setBrokerCharges(0.0);
        transaction.setMiscCharges(0.0);
        transaction.setTransactionDate(LocalDate.now(clock));
        transaction.setOrderId("ORDER_ID");
        transaction.setOrderExecutionTime(LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
        transaction.setComment("comments");
        return transaction;
    }
}
