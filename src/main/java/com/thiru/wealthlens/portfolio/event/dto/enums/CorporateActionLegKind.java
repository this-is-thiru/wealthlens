package com.thiru.wealthlens.portfolio.event.dto.enums;

/**
 * Typed leg kinds that compose a corporate action (W-540c2; {@code plans/W-540.md (tag docs-history-m6)} §B2).
 */
public enum CorporateActionLegKind {
    TO_INSTRUMENT,
    CASH_PER_UNIT,
    FACE_VALUE_TO,
    CALL,
    LAPSE
}
