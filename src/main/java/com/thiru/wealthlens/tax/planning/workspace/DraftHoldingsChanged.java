package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;
import java.util.List;

/**
 * That a holding this draft's profile is taxed on was corrected, reset or joined by another holder's since its last computation
 * (W-540d4, W-586g g3 D-1474, W-751): the holder's sale rows and profit-and-loss years were rewritten, so
 * the draft's figures no longer describe the trades it was computed from. Nothing is recomputed; the user re-runs. A
 * later change keeps {@code since} and appends its entry.
 *
 * @param since when the first change was seen, in UTC
 * @param accountHolderId the holder whose holding changed
 * @param correctionIds the corrections, in the order they were seen
 * @param resets the broker-and-holder resets, in the order they were seen (empty when read from a row stored before g3)
 * @param merges the holders merged into one, in the order they were seen (empty when read from a row stored before W-751)
 */
public record DraftHoldingsChanged(LocalDateTime since, String accountHolderId, List<String> correctionIds,
        List<Reset> resets, List<Merge> merges) {

    public DraftHoldingsChanged {
        correctionIds = correctionIds == null ? List.of() : List.copyOf(correctionIds);
        resets = resets == null ? List.of() : List.copyOf(resets);
        merges = merges == null ? List.of() : List.copyOf(merges);
    }

    public DraftHoldingsChanged(LocalDateTime since, String accountHolderId, List<String> correctionIds) {
        this(since, accountHolderId, correctionIds, List.of(), List.of());
    }

    /** One merge recorded on the draft: the holder that was merged and is gone, and when. */
    public record Merge(String mergedHolderId, LocalDateTime at) {
    }

    /** One broker-and-holder reset recorded on the draft. */
    public record Reset(BrokerName brokerName, LocalDateTime at) {
    }
}
