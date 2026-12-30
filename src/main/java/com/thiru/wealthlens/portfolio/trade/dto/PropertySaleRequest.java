package com.thiru.wealthlens.portfolio.trade.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertyExpense;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * The sale of a land or building a user bought, or received by gift, will or inheritance, entered once, at the sale
 * (W-088g9, D-434; W-226). Every amount is the user's own: a co-owner enters their share, and a part sold enters that
 * part's price and cost. An expense map's keys are {@link PropertyExpense} names.
 */
@Data
@NoArgsConstructor
@ToString
public class PropertySaleRequest {

    @NotBlank
    @NameLength
    private String propertyName;

    /** The day the user bought or received the property. */
    @NotNull
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    @EntryDate
    private LocalDate acquiredOn;

    /**
     * How the user came to own it: {@code PURCHASE} (the default when left out), {@code GIFT}, {@code WILL} or
     * {@code INHERITANCE} (W-226).
     */
    private AcquisitionMode acquisitionMode;

    /** What the user paid: above nil for a purchase, nil for a property received by gift, will or inheritance. */
    @PositiveOrZero
    @AmountLimit
    private double costRupees;

    @NotNull
    private Map<String, @AmountLimit Double> acquisitionExpenses = new LinkedHashMap<>();

    @NotNull
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    @EntryDate
    private LocalDate transferredOn;

    @Positive
    @AmountLimit
    private double considerationRupees;

    @NotNull
    private Map<String, @AmountLimit Double> transferExpenses = new LinkedHashMap<>();

    /**
     * The value a State's stamp authority adopted, assessed or would assess for the sale's stamp duty (2025 s.2(105);
     * 1961 s.50C(1)); the tax side compares it with the price (W-088g6).
     */
    @NotNull
    @Positive
    @AmountLimit
    private Double stampDutyValueRupees;

    /**
     * The agreement that fixed the price before the sale was registered, where there was one (W-088g6b); entering it
     * chooses to be taxed on the stamp duty value on its date where the law lets that value be taken. Leave it out
     * otherwise.
     */
    @Valid
    private PropertyAgreement agreement;

    /**
     * Capital spending on additions or alterations, each with its date (W-088g7); the tax side decides which are a cost of
     * improvement. Leave it out or empty if there were none.
     */
    @NotNull
    @Valid
    private List<PropertyImprovement> improvements = new ArrayList<>();

    /**
     * The property's fair market value on a date, for a property held before the date the law lets that value be taken as
     * its cost (W-088g8); entering it chooses to be taxed on it in place of the price. Leave it out to be taxed on the price.
     */
    @Valid
    private PropertyValuation valuation;

    /**
     * For a property received by gift, will or inheritance, the last owner who acquired it otherwise, with their date, cost,
     * expenses and improvements (W-226); required for those modes, refused for a purchase.
     */
    @Valid
    private PropertyPreviousOwner previousOwner;

    /**
     * The amount taxed as the user's income when they received the property — a gift from someone not a relative, or a
     * purchase below its stamp-duty value — as their return for that year shows it (W-453b); whether it goes into the cost
     * is the tax side's rule data (2025 s.73(1) Table Sl. 17; 1961 s.49(4)). Leave it out where none was taxed.
     */
    @Positive
    @AmountLimit
    private Double taxedOnReceiptRupees;

    /** Optional kind of land or building (W-088i4); omitted conservatively withholds the s.86(1)/s.54F(1) exemption. */
    private PropertyKind propertyKind;

    /** The account holder the property was theirs, by its id ({@code GET /account-holders}); none means the login's own (W-502a). */
    private String accountHolderId;
}
