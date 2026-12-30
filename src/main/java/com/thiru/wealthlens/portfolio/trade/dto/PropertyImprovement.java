package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.dto.AmountLimit;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/**
 * Capital spending on additions or alterations to a property its owner sold, entered with the sale (W-088g7): only
 * spending not deducted under any other head of income, such as house property or business (2025 s.90(2); 1961
 * s.55(1)(b)). Stored as entered; whether it is a cost of improvement — the date spending counts from — is the tax
 * side's rule data, never decided here.
 *
 * @param improvedOn the date the spending was incurred; on or after the purchase and on or before the sale
 * @param costRupees the amount spent; above nil
 */
@NamedInterface(name = "gains", propagate = false)
public record PropertyImprovement(@NotNull LocalDate improvedOn, @Positive @AmountLimit double costRupees) {
}
