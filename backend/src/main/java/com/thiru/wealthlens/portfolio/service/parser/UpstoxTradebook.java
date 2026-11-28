package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;

/**
 * Reads Upstox's equity trade statement — layout C, the owner's 2022-23 sample (W-440c2, D-1059; {@code plans/W-440.md} §3): the
 * sheet, header and row rules of {@link TradebookSheet}, and each cell as that file writes it. The fund layouts A and B have other
 * headers and are refused until C6 and C10 are ruled. Upstox names no order, so a trade carries none; its instrument is its scrip
 * code, registered for UPSTOX (W-440b).
 */
public final class UpstoxTradebook {

    static final List<String> HEADER = List.of("Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type",
            "Trade Num", "Trade Time", "Side", "Quantity", "Price");

    /** Every row of the sample is NSE; BSE is not accepted until a file shows it. */
    private static final Set<String> EXCHANGES = Set.of("NSE");

    /** {@code Buy} as layout C writes it; {@code Sell} as Upstox's 2025-26 statement (layout B) writes it. */
    private static final Map<String, TransactionType> SIDES = Map.of("Buy", TransactionType.BUY, "Sell", TransactionType.SELL);

    /** Half a paisa: {@code Amount} is written to the paisa, and equals quantity × price on every row of the sample. */
    private static final double HALF_PAISA = 0.005;

    private UpstoxTradebook() {
    }

    public static List<BrokerTrade> read(InputStream file) {
        return TradebookSheet.read(file, "Upstox equity trade statement (the fund layouts wait on rulings C6 and C10)", HEADER,
                UpstoxTradebook::trade);
    }

    private static BrokerTrade trade(TradebookRow row) {
        LocalDate tradeDate = date(row);
        String company = row.required("Company");
        String exchange = row.oneOf("Exchange", EXCHANGES);
        row.oneOf("Segment", Set.of("EQ"));
        String scripCode = row.required("Scrip Code");
        row.oneOf("Instrument Type", Set.of("Equity"));
        row.required("Trade Num");
        LocalTime time = time(row);
        TransactionType side = SIDES.get(row.oneOf("Side", SIDES.keySet()));
        double quantity = row.quantity("Quantity", AssetType.EQUITY);
        double price = row.positive("Price");
        double amount = row.number("Amount");
        if (Math.abs(amount - quantity * price) >= HALF_PAISA) {
            throw row.refused("Amount", amount, "not Quantity × Price (" + quantity * price + "), as every row of this layout is");
        }
        return new BrokerTrade(row.number(), company, InstrumentAliasKind.SCRIP_CODE, scripCode, tradeDate, exchange, AssetType.EQUITY,
                side, quantity, price, null, LocalDateTime.of(tradeDate, time));
    }

    /** A whole day number in a cell formatted as a date, as the sample writes it ({@code dd-MM-yyyy}). */
    private static LocalDate date(TradebookRow row) {
        Cell cell = row.cell("Date");
        if (cell == null || cell.getCellType() != CellType.NUMERIC || !DateUtil.isCellDateFormatted(cell)
                || cell.getNumericCellValue() != Math.rint(cell.getNumericCellValue())) {
            throw row.refused("Date", cell, "the statement writes a date as a date cell holding a whole day");
        }
        return cell.getLocalDateTimeCellValue().toLocalDate();
    }

    private static LocalTime time(TradebookRow row) {
        String value = row.required("Trade Time");
        if (value.length() != "HH:mm:ss".length()) {
            throw row.refused("Trade Time", value, "the statement writes a time as HH:mm:ss");
        }
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException notATime) {
            throw row.refused("Trade Time", value, "the statement writes a time as HH:mm:ss");
        }
    }
}
