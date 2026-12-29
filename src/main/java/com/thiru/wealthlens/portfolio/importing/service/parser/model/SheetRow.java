package com.thiru.wealthlens.portfolio.importing.service.parser.model;

/** What a sheet's row says, with the row as the spreadsheet numbers it, so whatever is said of it names the row its owner sees (W-859). */
public record SheetRow<RequestType>(int row, RequestType request) {
}
