package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PaymentMode;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/**
 * One payment towards a property's price, entered with the agreement that fixed it (W-088g6b). Stored as entered; whether
 * its mode counts is the tax side's rule data.
 *
 * @param paidOn the date it was paid; on or before the sale
 * @param rupees what was paid; above nil
 * @param mode how it was paid
 */
@NamedInterface(name = "gains", propagate = false)
public record PropertyPayment(@NotNull @EntryDate LocalDate paidOn, @Positive @AmountLimit double rupees, @NotNull PaymentMode mode) {
}
