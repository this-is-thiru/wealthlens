package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import lombok.With;

/**
 * A stock whose rows in a broker's file were refused together (W-824).
 *
 * @param row the row that was refused, as a spreadsheet numbers it; the stock's first where none alone is the cause
 * @param rowsNotRecorded how many rows were left out with it
 * @param stockName the stock's name on file (W-928); null while it has none, and until the answer reads it
 */
public record RefusedStock(String stockCode, int row, int rowsNotRecorded, TradeRefusalReason reason,
        @With String stockName) implements RefusalFacts {

    public static RefusedStock of(String stockCode, int row, int rowsNotRecorded, IllegalArgumentException refused) {
        return new RefusedStock(stockCode, row, rowsNotRecorded, TradeRefusal.reasonOf(refused), null);
    }
}
