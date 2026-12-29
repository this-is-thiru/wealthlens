package com.thiru.wealthlens.portfolio.importing.dto;

/**
 * What became of a filled-in template's trades, counted as {@link TradebookImportAnswer} counts a broker's file (W-861).
 *
 * @param recorded trades recorded now
 * @param alreadyRecorded trades an earlier upload had recorded
 * @param held trades that wait for the owner's answer
 */
public record TemplateImportAnswer(int recorded, int alreadyRecorded, int held) {
}
