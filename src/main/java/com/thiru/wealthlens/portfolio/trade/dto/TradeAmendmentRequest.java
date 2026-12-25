package com.thiru.wealthlens.portfolio.trade.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** One trade correction (W-540k K2): {@code VOID}, or {@code AMEND} with the quantity, price or date to change. */
public record TradeAmendmentRequest(
        @NotNull AmendmentKind kind,
        @NotBlank String reason,
        Double quantity,
        Double price,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate transactionDate) {
}
