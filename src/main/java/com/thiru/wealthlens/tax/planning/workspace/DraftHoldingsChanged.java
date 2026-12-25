package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;
import java.util.List;

/**
 * That a holding this draft's profile is taxed on was corrected or reset since its last computation (W-540d4,
 * W-586g g3 D-1474): a rebuild or broker-and-holder reset rewrote the holder's sale rows and profit-and-loss years, so
 * the draft's figures no longer describe the trades it was computed from. Nothing is recomputed; the user re-runs. A
 * later correction or reset keeps {@code since} and appends its entry.
 *
 * @param since when the first change was seen, in UTC
 * @param accountHolderId the holder whose holding changed
 * @param correctionIds the corrections, in the order they were seen
 * @param resets the broker-and-holder resets, in the order they were seen (empty when read from a row stored before g3)
 */
public record DraftHoldingsChanged(LocalDateTime since, String accountHolderId, List<String> correctionIds,
        List<Reset> resets) {

    public DraftHoldingsChanged {
        correctionIds = correctionIds == null ? List.of() : List.copyOf(correctionIds);
        resets = resets == null ? List.of() : List.copyOf(resets);
    }

    public DraftHoldingsChanged(LocalDateTime since, String accountHolderId, List<String> correctionIds) {
        this(since, accountHolderId, correctionIds, List.of());
    }

    /** One broker-and-holder reset recorded on the draft. */
    public record Reset(BrokerName brokerName, LocalDateTime at) {
    }
}
