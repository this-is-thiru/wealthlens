package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * A property's fair market value on a date, entered with its sale (W-088g8), and its stamp-duty value on that date where
 * one is available. Entering it is the owner's election to be taxed on it in place of the price (D-1214 C1a). Stored as
 * entered; whether it can be taken — the date it must be for, the asset and the cap — is the tax side's rule data, never
 * decided here.
 *
 * @param valuedOn the date the value is for
 * @param fairMarketValueRupees the property's fair market value on that date; above nil
 * @param stampDutyValueRupees its stamp-duty value on that date, where one is available; above nil where given
 */
@NamedInterface(name = "gains", propagate = false)
public record PropertyValuation(@NotNull @EntryDate LocalDate valuedOn, @Positive @AmountLimit double fairMarketValueRupees,
        @Positive @AmountLimit Double stampDutyValueRupees) {

    /** The valuation a stored sale carries; empty for a row with none, including every row written before V29. */
    public static Optional<PropertyValuation> storedOn(TradeOutcomeEntity row) {
        return row.getValuationDate() == null ? Optional.empty()
                : Optional.of(new PropertyValuation(row.getValuationDate(), row.getValuationFairMarketValue(),
                        row.getValuationStampDutyValue()));
    }
}
