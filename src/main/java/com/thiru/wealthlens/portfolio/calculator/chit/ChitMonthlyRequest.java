package com.thiru.wealthlens.portfolio.calculator.chit;

import com.thiru.wealthlens.shared.dto.EntryDate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A single full-ticket monthly INR chit, as the subscriber enters it (MVP).
 *
 * <p>Amounts are rupees, exact to paise. The length is an instalment count or years plus months; both, if
 * given, must agree. The payout is an amount with a month number or an explicit date. The optional
 * {@code difference} explains why the payout is below the gross prize basis.
 */
public record ChitMonthlyRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal grossAmount,
        @Min(1) Integer instalmentCount,
        @Min(0) @Max(100) Integer durationYears,
        @Min(0) @Max(1200) Integer durationMonths,
        @NotNull @EntryDate LocalDate firstInstalmentDate,
        @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal defaultMonthlyAmount,
        List<@NotNull @Valid MonthlyOverride> overrides,
        @NotNull @Valid Payout payout,
        @Valid Difference difference,
        BigDecimal benchmark,
        @EntryDate LocalDate valuationDate,
        @Valid MirrAssumptions mirrAssumptions) {

    /** Annual funding and reinvestment rates, expressed as decimal fractions. */
    public record MirrAssumptions(
            @NotNull @DecimalMin(value = "-1", inclusive = false) BigDecimal fundingRate,
            @NotNull @DecimalMin(value = "-1", inclusive = false) BigDecimal reinvestmentRate) {
    }

    /** One instalment's replacement planned amount; zero is allowed and is a real entry. */
    public record MonthlyOverride(@NotNull @Min(1) Integer instalmentNumber,
                                  @NotNull @DecimalMin("0.00") @Digits(integer = 11, fraction = 2) BigDecimal amount) {
    }

    /** The payout: its net cash amount, and exactly one of a month number or an explicit date. */
    public record Payout(@NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal amount, @Min(1) Integer monthNumber, @EntryDate LocalDate date) {
    }

    /** Why the payout is below the gross prize basis; a missing part is left unexplained. */
    public record Difference(@DecimalMin("0.00") @Digits(integer = 11, fraction = 2) BigDecimal auctionDiscount, @Valid Deferred deferred,
                             List<@NotNull @Valid Offset> offsets, @Valid Credit subscriberCredit) {
    }

    /** Cash received later than the primary payout. */
    public record Deferred(@NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal amount, @NotNull @EntryDate LocalDate date) {
    }

    /** A non-cash amount that satisfies one instalment's subscription. */
    public record Offset(@NotNull @Min(1) Integer month, @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal amount) {
    }

    /** The subscriber's share of the discount, credited against one instalment. */
    public record Credit(@NotNull @Min(1) Integer month, @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal amount) {
    }
}
