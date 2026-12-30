package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * One own-account custody transfer as a caller states it (W-525a): from one broker of the holder to another, FIFO or the
 * named source lots, with the depository participant charge recorded as a fact.
 */
public record CustodyTransferRequest(
        String accountHolderId,
        @NotNull BrokerName fromBroker,
        @NotNull BrokerName toBroker,
        @NotNull AssetType assetType,
        @NotBlank String stockCode,
        @NoteLength String stockName,
        String isin,
        @NotNull @AmountLimit Double quantity,
        @NotNull @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate transferDate,
        @AmountLimit Double dpCharge,
        @NoteLength String notes,
        List<String> sourceLotIds) {
}
