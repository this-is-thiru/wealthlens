package com.thiru.wealthlens.portfolio.importing.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * The date a user's imports from one broker, for one holder, start from (W-440c1, D-1057 C8a). The holder is named by its id; none
 * means the login's own (W-502a).
 */
public record BrokerImportStartRequest(@NotNull BrokerName brokerName, String accountHolderId,
        @NotNull @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate startsOn) {
}
