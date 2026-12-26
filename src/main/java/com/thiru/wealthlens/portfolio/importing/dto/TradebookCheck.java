package com.thiru.wealthlens.portfolio.importing.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.util.List;

/**
 * What importing a broker's file would find, told before anything is recorded (W-725).
 *
 * @param newTrades trades no earlier import has recorded or left waiting; importing them can still hold or refuse some, such as a sale
 *                  of more shares than are held
 * @param ipoAllotments the file's IPO allotments, listed nowhere else here: each is known only by its credit date, which the file lacks
 * @param trades the file's trades in its own order
 */
public record TradebookCheck(String accountHolderId, int newTrades, int alreadyRecorded, int ipoAllotments, List<Row> trades) {

    public TradebookCheck {
        trades = List.copyOf(trades);
    }

    /**
     * @param row the row's number in the file
     * @param stockCode absent while the stock is not on file; the trade then waits until it is
     * @param alreadyRecorded whether an earlier import recorded the trade or left it waiting
     */
    public record Row(int row, String stockCode, String stockName, TransactionType transactionType,
                      @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate tradeDate,
                      String exchangeName, double quantity, double price, boolean alreadyRecorded) {
    }
}
