package com.thiru.wealthlens.portfolio.export.service;

import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.profitloss.dto.charges.AssetCharges;
import com.thiru.wealthlens.portfolio.profitloss.dto.charges.ChargeNote;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.parser.ExcelColumn;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;

/**
 * Every exported column, declared once.
 *
 * <p>Two endpoints download a portfolio — the fixed holding-type export and the selective one — and
 * they used to run on separate frameworks with separate column lists. The computed charge columns
 * reached one of them, so two downloads of the same holdings disagreed about what data a holding
 * has. One list means that cannot recur.
 *
 * <p><b>The {@code field} names are API.</b> They are what a caller puts in
 * {@code EntityExportRequest.selectedColumns}, so they are kept exactly as the superseded writers
 * spelled them. The headings beside them can be reworded; these cannot, without breaking callers.
 */
public final class PortfolioExportColumns {

    private PortfolioExportColumns() {
    }

    /**
     * A holding, as both portfolio downloads present it.
     *
     * <p>The computed charges sit beside the user-entered ones rather than replacing them. They are
     * different figures — one is what the broker was believed to have charged, the other what the
     * engine worked out — and Phase B exists so the two can be compared.
     */
    public static final List<ExcelColumn<AssetResponse>> ASSETS = List.of(
            ExcelColumn.text("email", ExcelHeaders.EMAIL, AssetResponse::getEmail),
            ExcelColumn.text("stockName", ExcelHeaders.STOCK_NAME, AssetResponse::getStockName),
            ExcelColumn.text("stockCode", ExcelHeaders.STOCK_CODE, AssetResponse::getStockCode),
            ExcelColumn.text("accountHolder", ExcelHeaders.ACCOUNT_HOLDER, AssetResponse::getAccountHolder),
            ExcelColumn.quantity("quantity", ExcelHeaders.QUANTITY, AssetResponse::getQuantity),
            ExcelColumn.quantity("totalQuantity", ExcelHeaders.TOTAL_QUANTITY, AssetResponse::getTotalQuantity),
            ExcelColumn.moneyIfKnown("price", ExcelHeaders.PRICE, AssetResponse::getPrice),
            ExcelColumn.moneyIfKnown("totalValue", ExcelHeaders.TOTAL_VALUE, AssetResponse::getTotalValue),
            ExcelColumn.text("exchangeName", ExcelHeaders.EXCHANGE_NAME, AssetResponse::getExchangeName),
            ExcelColumn.text("brokerName", ExcelHeaders.BROKER_NAME, asset -> name(asset.getBrokerName())),
            ExcelColumn.text("assetType", ExcelHeaders.ASSET_TYPE, asset -> name(asset.getAssetType())),
            ExcelColumn.date("maturityDate", ExcelHeaders.MATURITY_DATE, AssetResponse::getMaturityDate),
            ExcelColumn.money("brokerCharges", ExcelHeaders.BROKER_CHARGES, AssetResponse::getBrokerCharges),
            ExcelColumn.money("miscCharges", ExcelHeaders.MISC_CHARGES, AssetResponse::getMiscCharges),
            ExcelColumn.money("computedBuyCharges", ExcelHeaders.COMPUTED_BUY_CHARGES, side(AssetCharges::getBuy)),
            ExcelColumn.money("computedSellCharges", ExcelHeaders.COMPUTED_SELL_CHARGES, side(AssetCharges::getSell)),
            ExcelColumn.money("totalComputedCharges", ExcelHeaders.TOTAL_COMPUTED_CHARGES,
                    asset -> asset.getCharges() == null ? 0.0 : asset.getCharges().getTotal()));

    /** The per-date breakdown behind a holding, on its own sheet. */
    public static final List<ExcelColumn<TransactionQuantity>> TRANSACTION_QUANTITIES = List.of(
            ExcelColumn.text("stockCode", ExcelHeaders.STOCK_CODE, TransactionQuantity::stockCode),
            ExcelColumn.text("brokerName", ExcelHeaders.BROKER_NAME, TransactionQuantity::brokerName),
            ExcelColumn.text("transactionDate", ExcelHeaders.TRANSACTION_DATE, TransactionQuantity::transactionDate),
            ExcelColumn.quantity("quantity", ExcelHeaders.QUANTITY, TransactionQuantity::quantity),
            ExcelColumn.text("costEvidence", ExcelHeaders.COST_EVIDENCE, row -> name(row.costEvidence())),
            ExcelColumn.text("acquisitionDateBound", ExcelHeaders.ACQUISITION_DATE_BOUND,
                    row -> name(row.acquisitionDateBound())));

    /** An entry of the holdings' history, trade or not; an unrecorded sum is an empty cell beside what {@code cashRecord} says. */
    public static final List<ExcelColumn<HoldingEntryResponse>> HOLDING_ENTRIES = List.of(
            ExcelColumn.date("date", ExcelHeaders.DATE, HoldingEntryResponse::date),
            ExcelColumn.text("kind", ExcelHeaders.ENTRY_KIND, entry -> name(entry.kind())),
            ExcelColumn.text("stockCode", ExcelHeaders.STOCK_CODE, HoldingEntryResponse::stockCode),
            ExcelColumn.text("stockName", ExcelHeaders.STOCK_NAME, HoldingEntryResponse::stockName),
            ExcelColumn.text("assetType", ExcelHeaders.ASSET_TYPE, entry -> name(entry.assetType())),
            ExcelColumn.text("brokerName", ExcelHeaders.BROKER_NAME, entry -> name(entry.brokerName())),
            ExcelColumn.text("fromBroker", ExcelHeaders.FROM_BROKER, entry -> name(entry.fromBroker())),
            ExcelColumn.text("toBroker", ExcelHeaders.TO_BROKER, entry -> name(entry.toBroker())),
            ExcelColumn.text("direction", ExcelHeaders.DIRECTION, entry -> name(entry.direction())),
            ExcelColumn.text("reasonCode", ExcelHeaders.REASON_CODE, entry -> name(entry.reasonCode())),
            ExcelColumn.text("corporateActionType", ExcelHeaders.CORPORATE_ACTION, entry -> name(entry.corporateActionType())),
            ExcelColumn.quantity("quantity", ExcelHeaders.QUANTITY, HoldingEntryResponse::quantity),
            ExcelColumn.moneyIfKnown("price", ExcelHeaders.PRICE, HoldingEntryResponse::price),
            ExcelColumn.moneyIfKnown("charges", ExcelHeaders.CHARGES, HoldingEntryResponse::charges),
            ExcelColumn.text("cashRecord", ExcelHeaders.CASH_RECORD, entry -> name(entry.cashRecord())),
            ExcelColumn.moneyIfKnown("cashFlowRupees", ExcelHeaders.CASH_FLOW, HoldingEntryResponse::cashFlowRupees));

    /** A recorded trade, for the transaction download. */
    public static final List<ExcelColumn<TransactionEntity>> TRANSACTIONS = List.of(
            ExcelColumn.text("email", ExcelHeaders.EMAIL, TransactionEntity::getEmail),
            ExcelColumn.text("stockCode", ExcelHeaders.STOCK_CODE, TransactionEntity::getStockCode),
            ExcelColumn.text("stockName", ExcelHeaders.STOCK_NAME, TransactionEntity::getStockName),
            ExcelColumn.text("assetType", ExcelHeaders.ASSET_TYPE, txn -> name(txn.getAssetType())),
            ExcelColumn.text("exchangeName", ExcelHeaders.EXCHANGE_NAME, TransactionEntity::getExchangeName),
            ExcelColumn.text("brokerName", ExcelHeaders.BROKER_NAME, txn -> name(txn.getBrokerName())),
            ExcelColumn.text("transactionType", ExcelHeaders.TRANSACTION_TYPE, txn -> name(txn.getTransactionType())),
            ExcelColumn.quantity("quantity", ExcelHeaders.QUANTITY, TransactionEntity::getQuantity),
            ExcelColumn.money("price", ExcelHeaders.PRICE, TransactionEntity::getPrice),
            ExcelColumn.money("totalValue", ExcelHeaders.TOTAL_VALUE, TransactionEntity::getTotalValue),
            ExcelColumn.date("maturityDate", ExcelHeaders.MATURITY_DATE, TransactionEntity::getMaturityDate),
            ExcelColumn.money("brokerCharges", ExcelHeaders.BROKER_CHARGES, TransactionEntity::getBrokerCharges),
            ExcelColumn.money("miscCharges", ExcelHeaders.MISC_CHARGES, TransactionEntity::getMiscCharges),
            ExcelColumn.date("transactionDate", ExcelHeaders.TRANSACTION_DATE, TransactionEntity::getTransactionDate));

    /**
     * The upload template.
     *
     * <p>Deliberately not {@link #TRANSACTIONS}: the template carries exactly the columns the upload parser reads
     * ({@code AssetRequestParser.columns()}), in its order — no {@code email} or {@code totalValue}, which it ignores,
     * and the order columns and {@code comments}, which it reads and the export does not produce (W-372).
     */
    public static final List<ExcelColumn<TransactionEntity>> TRANSACTION_TEMPLATE = List.of(
            ExcelColumn.text("stockCode", ExcelHeaders.STOCK_CODE, TransactionEntity::getStockCode),
            ExcelColumn.text("stockName", ExcelHeaders.STOCK_NAME, TransactionEntity::getStockName),
            ExcelColumn.text("isin", ExcelHeaders.ISIN, TransactionEntity::getIsin),
            ExcelColumn.text("exchangeName", ExcelHeaders.EXCHANGE_NAME, TransactionEntity::getExchangeName),
            ExcelColumn.text("brokerName", ExcelHeaders.BROKER_NAME, txn -> name(txn.getBrokerName())),
            // The sample row is the login's own account, by the name the register gives it until renamed (W-502b).
            ExcelColumn.text("accountHolder", ExcelHeaders.ACCOUNT_HOLDER, txn -> AccountHolders.OWN_NAME),
            ExcelColumn.text("segment", ExcelHeaders.SEGMENT, txn -> name(txn.getSegment())),
            ExcelColumn.text("assetType", ExcelHeaders.ASSET_TYPE, txn -> name(txn.getAssetType())),
            ExcelColumn.date("maturityDate", ExcelHeaders.MATURITY_DATE, TransactionEntity::getMaturityDate),
            ExcelColumn.money("price", ExcelHeaders.PRICE, TransactionEntity::getPrice),
            ExcelColumn.quantity("quantity", ExcelHeaders.QUANTITY, TransactionEntity::getQuantity),
            ExcelColumn.text("transactionType", ExcelHeaders.TRANSACTION_TYPE, txn -> name(txn.getTransactionType())),
            ExcelColumn.date("transactionDate", ExcelHeaders.TRANSACTION_DATE, TransactionEntity::getTransactionDate),
            ExcelColumn.money("brokerCharges", ExcelHeaders.BROKER_CHARGES, TransactionEntity::getBrokerCharges),
            ExcelColumn.money("miscCharges", ExcelHeaders.MISC_CHARGES, TransactionEntity::getMiscCharges),
            ExcelColumn.text("orderId", ExcelHeaders.ORDER_ID, TransactionEntity::getOrderId),
            // The upload reads this column as text in its own format, not as a spreadsheet date.
            ExcelColumn.text("orderExecutionTime", ExcelHeaders.ORDER_EXECUTION_TIME,
                    txn -> uploadTime(txn.getOrderExecutionTime())),
            ExcelColumn.text("timeZone", ExcelHeaders.TIME_ZONE, TransactionEntity::getTimezoneId),
            ExcelColumn.text("comments", ExcelHeaders.COMMENTS, TransactionEntity::getComment));

    /** One holding's quantity for one (buy date, cost evidence, acquisition-date bound) group, flattened for the second sheet. */
    public record TransactionQuantity(String stockCode, String brokerName, String transactionDate,
                                      Double quantity, CostEvidence costEvidence,
                                      AcquisitionDateBound acquisitionDateBound) {
    }

    /**
     * One side of a holding's computed charges, as a figure rather than an absence.
     *
     * <p>The response distinguishes "never priced" from "charged nothing" by leaving the note null,
     * which matters to an API caller deciding what to display. A spreadsheet column cannot carry
     * that distinction, and a blank cell in a money column reads as data loss, so both become zero.
     */
    private static Function<AssetResponse, Double> side(Function<AssetCharges, ChargeNote> sideOf) {
        return asset -> {
            AssetCharges charges = asset.getCharges();
            if (charges == null) {
                return 0.0;
            }
            ChargeNote note = sideOf.apply(charges);
            return note == null ? 0.0 : note.getTotal();
        };
    }

    private static String uploadTime(LocalDateTime time) {
        return time == null ? null : time.format(DateTimeFormatter.ofPattern(TCollectionUtil.DATE_TIME_FORMAT));
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
