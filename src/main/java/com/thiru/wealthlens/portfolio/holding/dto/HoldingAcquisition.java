package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;

/** The entry a held lot came from (W-540q11), read back whole at {@code GET /api/v1/me/portfolio/holding-entries/{id}}. */
public record HoldingAcquisition(HoldingEntryKind kind, String id) {
}
