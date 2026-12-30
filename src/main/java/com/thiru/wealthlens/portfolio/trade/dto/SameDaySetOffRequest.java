package com.thiru.wealthlens.portfolio.trade.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** One share's day to set off: what was bought and sold in it becomes intraday (W-641). */
public record SameDaySetOffRequest(
        @NotBlank String stockCode,
        @NotNull BrokerName brokerName,
        @NotBlank String accountHolderId,
        @NotBlank String exchangeName,
        @NotNull @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate transactionDate,
        @NotBlank @NoteLength String reason) {
}
