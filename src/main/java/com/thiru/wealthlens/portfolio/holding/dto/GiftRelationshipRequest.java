package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import jakarta.validation.constraints.NotNull;

/** What the receiver of a recorded gift was to its giver on the day of the gift (W-968). */
public record GiftRelationshipRequest(@NotNull GiftRelationship relationship) {
}
