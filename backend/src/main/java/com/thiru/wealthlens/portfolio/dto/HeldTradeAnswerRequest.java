package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeAnswer;
import jakarta.validation.constraints.NotNull;

/** The owner's answer to a held row (W-440e1, D-1063 C16). */
public record HeldTradeAnswerRequest(@NotNull HeldTradeAnswer answer) {
}
