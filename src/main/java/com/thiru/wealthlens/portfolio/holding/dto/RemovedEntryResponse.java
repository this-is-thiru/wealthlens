package com.thiru.wealthlens.portfolio.holding.dto;

import java.time.LocalDateTime;

/**
 * An entry that no longer counts (W-834): one its owner removed, or an opening position a later import explained.
 *
 * @param removedAt absent for one removed before the day was kept (W-730)
 * @param reason absent when none was given
 */
public record RemovedEntryResponse(HoldingEntryResponse entry, LocalDateTime removedAt, String reason) {
}
