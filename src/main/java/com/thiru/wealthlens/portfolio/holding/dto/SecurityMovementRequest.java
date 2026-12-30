package com.thiru.wealthlens.portfolio.holding.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * One security movement as a caller states it (W-540h1): a credit with its depository reason code, its quantity, its credit date
 * (R-1) and the cost the credit states. The holder is named by {@code accountHolderId}, or left out for the login's own.
 */
public record SecurityMovementRequest(
        String accountHolderId,
        BrokerName brokerName,
        AssetType assetType,
        @NotBlank String stockCode,
        @NoteLength String stockName,
        String isin,
        @NotNull MovementDirection direction,
        @NotNull MovementReasonCode reasonCode,
        @NotNull @AmountLimit Double quantity,
        @NotNull @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate movementDate,
        @AmountLimit Double unitCost,
        @AmountLimit Double totalCost,
        @AmountLimit Double charges,
        @NoteLength String notes,
        @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate allotmentOrTransferDate,
        @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate previousOwnerAcquisitionDate,
        String counterpartyHolderId,
        @EntryDate @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate acquisitionDate,
        AcquisitionDateBound acquisitionDateBound,
        AcquisitionMode acquisitionMode,
        OpeningSource openingSource,
        Boolean costUnknown,
        PreviousOwnerAcquisition previousOwnerAcquisition) {
}
