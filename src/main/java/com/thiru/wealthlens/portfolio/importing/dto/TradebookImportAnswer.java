package com.thiru.wealthlens.portfolio.importing.dto;

import java.util.List;

/**
 * What became of a broker's file, counted (W-722).
 *
 * @param recorded trades recorded now
 * @param alreadyRecorded trades an earlier import or upload had recorded
 * @param held trades that wait: for the owner's answer, for missing dates or for their stock to be on file
 * @param ipoCredits the file's IPO allotments, counted the same way
 * @param openingsRecorded openings recorded from suggestions once the file's dates were covered
 * @param refusals one line for each stock whose rows were refused while others were recorded, starting with the stock's code
 * @param refusedStocks the same stocks as facts, each with its row and a reason code (W-824)
 * @param summary the same in words, as {@code POST /transactions/broker-imports} answers it
 */
public record TradebookImportAnswer(int recorded, int alreadyRecorded, int held, IpoCredits ipoCredits, int openingsRecorded,
                                    List<String> refusals, List<RefusedStock> refusedStocks, String summary) {

    public TradebookImportAnswer {
        refusals = List.copyOf(refusals);
        refusedStocks = List.copyOf(refusedStocks);
    }

    public record IpoCredits(int recorded, int alreadyRecorded, int held) {
    }
}
