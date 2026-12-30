package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import org.springframework.modulith.NamedInterface;

/**
 * The agreement that fixed a property's price before the sale was registered, entered with the sale (W-088g6b): its date,
 * the stamp duty value on that date and what was paid towards the price, each payment with its date and mode. Entering it
 * is the owner's choice to be taxed on that value in place of the one on the registration (D-1215 C1a). Stored as
 * entered; whether it can be taken — the dates, and which modes count — is the tax side's rule data, never decided here.
 *
 * @param agreedOn the date of the agreement; on or before the sale
 * @param stampDutyValueRupees the stamp duty value on that date; above nil
 * @param payments what was paid towards the price, by the sale; may be empty
 */
@NamedInterface(name = "gains", propagate = false)
public record PropertyAgreement(@NotNull @EntryDate LocalDate agreedOn, @Positive @AmountLimit double stampDutyValueRupees,
        @NotNull @Valid List<PropertyPayment> payments) {
}
