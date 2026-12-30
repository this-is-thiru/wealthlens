package com.thiru.wealthlens.portfolio.charges.dto.request;

import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * What a registered demat account becomes, whole (W-772). Its broker and number are what it is billed under, so they are not here: an account
 * entered under a wrong number is closed and the right one registered.
 */
public record ChargeAccountChanges(@NotBlank String accountHolderId, String planCode, @EntryDate LocalDate openedOn,
        @NotNull AmcChargeFrequency amcFrequency, @NotNull EntityStatus status) {
}
