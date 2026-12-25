package com.thiru.wealthlens.portfolio.export.service;

import com.thiru.wealthlens.portfolio.export.service.PortfolioExportColumns.TransactionQuantity;
import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.LotEvidence;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.parser.ExcelColumn;
import com.thiru.wealthlens.shared.util.parser.ExcelSheet;
import com.thiru.wealthlens.shared.util.parser.ExcelWorkbooks;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The portfolio's Excel downloads.
 *
 * <p>Every export the application produces now goes through here and out via {@link ExcelWorkbooks},
 * replacing the two mechanisms that used to do it separately — {@code ExcelBuilder} for the fixed
 * holding-type download and {@code export/writer/**} for the selective one.
 */
public final class PortfolioExcelExporter {

    private static final String ASSETS_SHEET = "ASSETS";
    private static final String TRANSACTIONS_SHEET = "TRANSACTIONS";
    private static final String HOLDING_ENTRIES_SHEET = "HOLDING ENTRIES";

    private PortfolioExcelExporter() {
    }

    /**
     * The holdings, optionally with the per-date breakdown on a second sheet.
     *
     * @param selectedColumns the caller's chosen columns, or empty for all of them
     */
    public static ByteArrayInputStream assets(List<AssetResponse> assets, List<String> selectedColumns,
                                              boolean includeTransactionQuantities) {
        List<ExcelSheet<?>> sheets = new ArrayList<>();
        sheets.add(new ExcelSheet<>(ASSETS_SHEET,
                ExcelColumn.select(PortfolioExportColumns.ASSETS, selectedColumns), assets));

        if (includeTransactionQuantities) {
            sheets.add(new ExcelSheet<>(TRANSACTIONS_SHEET,
                    PortfolioExportColumns.TRANSACTION_QUANTITIES, transactionQuantities(assets)));
        }
        return ExcelWorkbooks.toStream(sheets);
    }

    public static ByteArrayInputStream transactions(List<TransactionEntity> transactions,
                                                    List<String> selectedColumns) {
        return ExcelWorkbooks.toStream(List.of(new ExcelSheet<>(TRANSACTIONS_SHEET,
                ExcelColumn.select(PortfolioExportColumns.TRANSACTIONS, selectedColumns), transactions)));
    }

    public static ByteArrayInputStream holdingEntries(List<HoldingEntryResponse> entries, List<String> selectedColumns) {
        return ExcelWorkbooks.toStream(List.of(new ExcelSheet<>(HOLDING_ENTRIES_SHEET,
                ExcelColumn.select(PortfolioExportColumns.HOLDING_ENTRIES, selectedColumns), entries)));
    }

    /** The upload template: the columns the parser reads, and one row showing the shape. */
    public static ByteArrayInputStream transactionTemplate(List<TransactionEntity> sampleRows,
                                                           List<String> selectedColumns) {
        return ExcelWorkbooks.toStream(List.of(new ExcelSheet<>(TRANSACTIONS_SHEET,
                ExcelColumn.select(PortfolioExportColumns.TRANSACTION_TEMPLATE, selectedColumns), sampleRows)));
    }

    /**
     * Flattens each holding's per-lot evidence into rows.
     *
     * <p>A holding with no breakdown contributes none rather than failing the export: the list is
     * absent for any holding the portfolio view did not group, and losing the other hundred
     * holdings over one of them is the wrong trade.
     */
    private static List<TransactionQuantity> transactionQuantities(List<AssetResponse> assets) {
        List<TransactionQuantity> rows = new ArrayList<>();
        for (AssetResponse asset : assets) {
            List<LotEvidence> evidence = asset.getLotEvidence();
            if (evidence == null) {
                continue;
            }
            String broker = asset.getBrokerName() == null ? null : asset.getBrokerName().name();
            for (LotEvidence entry : evidence) {
                String date = entry.buyDate() == null ? null : TLocalDate.convertToString(entry.buyDate());
                rows.add(new TransactionQuantity(
                        asset.getStockCode(), broker, date, entry.quantity(),
                        entry.costEvidence(), entry.acquisitionDateBound()));
            }
        }
        return rows;
    }
}
