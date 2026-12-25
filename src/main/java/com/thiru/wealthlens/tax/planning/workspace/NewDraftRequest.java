package com.thiru.wealthlens.tax.planning.workspace;

/** What a client sends to start a draft: its label only, so any other field is refused as unknown (W-395b). */
public record NewDraftRequest(String label) {
}
