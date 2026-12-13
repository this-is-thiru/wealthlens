package com.thiru.wealthlens.taxplanning.workspace;

import java.time.LocalDateTime;
import java.util.List;

/**
 * That a holding this draft's profile is taxed on was corrected since its last computation (W-540d4): a rebuild rewrote the
 * holder's sale rows and profit-and-loss years, so the draft's figures no longer describe the trades it was computed from.
 * Nothing is recomputed; the user re-runs. A second correction keeps {@code since} and appends its id.
 *
 * @param since when the first correction was seen, in UTC
 * @param accountHolderId the holder whose holding changed
 * @param correctionIds the corrections, in the order they were seen
 */
public record DraftHoldingsChanged(LocalDateTime since, String accountHolderId, List<String> correctionIds) {

    public DraftHoldingsChanged {
        correctionIds = List.copyOf(correctionIds);
    }
}
