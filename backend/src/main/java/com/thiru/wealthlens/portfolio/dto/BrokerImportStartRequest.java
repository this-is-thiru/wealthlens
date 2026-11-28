package com.thiru.wealthlens.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** The date a user's imports from one broker, for one holder, start from (W-440c1, D-1057 C8a). */
public record BrokerImportStartRequest(@NotNull BrokerName brokerName, @NotBlank String accountHolder,
        @NotNull @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate startsOn) {
}
