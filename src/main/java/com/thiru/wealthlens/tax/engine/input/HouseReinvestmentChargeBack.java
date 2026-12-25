package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

/**
 * A house-reinvestment exemption an earlier tax year allowed, and what happened this year that may charge it after all
 * (2025 s.86(6), (7); 1961 s.54F(2), (3); W-088i3, D-1205).
 *
 * <p>The amount is the earlier year's — the capital gains its return left uncharged on the basis of the new house's cost
 * (s.86(1); s.54F(1)) — a fact of that year, as a {@link CarriedCapitalLoss} is. Whether the event falls within the period
 * the law sets, and so whether the amount is charged this year, is the rule data's ({@code RS-CG-CHARGEBACK}); this record
 * carries the facts alone. The original asset's facts are given as {@code portfolio} recorded them for its bucket, so the
 * rows that chose that gain's part choose this one's.
 *
 * <p>Another house counts only where its income is chargeable under the head "Income from house property" (s.86(6);
 * s.54F(2)) — a fact no record in this engine holds — so an entry is made only for such a house, as
 * {@link HouseReinvestment}'s counts are.
 *
 * <p>A deposit not wholly used when the period for the new house ends charges only a part: the amount not charged, less what
 * would not have been charged on the money actually used (s.86(4); s.54F(4) proviso; W-088i2, D-1551). The engine works that
 * part out from the {@link DepositUse}.
 *
 * @param transferDate the date of the original asset's transfer
 * @param newAssetOn when the new house was bought, or built; empty only where a deposit's period ended without one
 * @param event what happened this year
 * @param eventOn when it happened: the other house's purchase or construction, or the new house's transfer
 * @param notCharged the capital gains the earlier year did not charge on the basis of the new house's cost
 * @param assetKind the original asset's kind, such as {@code EQUITY}
 * @param sttOnAcquisition what the records said of securities transaction tax on the original asset's buy, such as
 *     {@code PAID}
 * @param sttOnTransfer what they said of it on the original asset's sale
 * @param acquisitionMode how the original asset was acquired, such as {@code PURCHASE}
 * @param depositUse what the unused deposit is measured on, given for {@link Event#DEPOSIT_PERIOD_ENDED} alone
 */
public record HouseReinvestmentChargeBack(
        LocalDate transferDate,
        Optional<LocalDate> newAssetOn,
        Event event,
        LocalDate eventOn,
        Money notCharged,
        String assetKind,
        String sttOnAcquisition,
        String sttOnTransfer,
        String acquisitionMode,
        Optional<DepositUse> depositUse) {

    /** What happened after the exemption was allowed. */
    public enum Event {
        /** Another residential house bought. */
        OTHER_HOUSE_PURCHASED,
        /** Another residential house built. */
        OTHER_HOUSE_CONSTRUCTED,
        /** The new house transferred. */
        NEW_HOUSE_TRANSFERRED,
        /** The period for using a deposit on the new house ended. */
        DEPOSIT_PERIOD_ENDED
    }

    /**
     * What the earlier year's exemption was measured on, and how much money then went into the new house.
     *
     * @param gain the earlier year's gain on the original asset, before the exemption
     * @param netConsideration that transfer's net consideration (s.86(10); s.54F Explanation)
     * @param utilised all that was spent on the new house within its period, before the deposit and out of it
     */
    public record DepositUse(Money gain, Money netConsideration, Money utilised) {

        public DepositUse {
            if (gain == null || netConsideration == null || utilised == null || gain.isLessThan(Money.ZERO)
                    || !netConsideration.isGreaterThan(Money.ZERO) || utilised.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException("A deposit's use needs the earlier gain, a net consideration above nil and"
                        + " the amount used, none negative, but was " + gain + ", " + netConsideration + ", " + utilised);
            }
        }
    }

    public HouseReinvestmentChargeBack {
        newAssetOn = newAssetOn == null ? Optional.empty() : newAssetOn;
        depositUse = depositUse == null ? Optional.empty() : depositUse;
        boolean depositEnded = event == Event.DEPOSIT_PERIOD_ENDED;
        if (Arrays.asList(transferDate, event, eventOn, notCharged).contains(null)
                || newAssetOn.isEmpty() && !depositEnded) {
            throw new IllegalArgumentException("A charge-back needs the transfer's date, the new house's date, the event,"
                    + " its date and the amount not charged");
        }
        requireDepositUseFits(event, notCharged, depositUse);
        if (notCharged.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("The amount not charged may not be negative: " + notCharged);
        }
        for (String fact : Arrays.asList(assetKind, sttOnAcquisition, sttOnTransfer, acquisitionMode)) {
            if (fact == null || fact.isBlank()) {
                throw new IllegalArgumentException("A charge-back needs the original asset's kind, its securities"
                        + " transaction tax on each side and its acquisition mode, but was given " + assetKind + ", "
                        + sttOnAcquisition + ", " + sttOnTransfer + ", " + acquisitionMode);
            }
        }
    }

    private static void requireDepositUseFits(Event event, Money notCharged, Optional<DepositUse> depositUse) {
        if (depositUse.isPresent() != (event == Event.DEPOSIT_PERIOD_ENDED)) {
            throw new IllegalArgumentException("A deposit's use is given for " + Event.DEPOSIT_PERIOD_ENDED
                    + ", and for no other event, but the event was " + event);
        }
        if (depositUse.filter(use -> use.gain().isLessThan(notCharged)).isPresent()) {
            throw new IllegalArgumentException("The amount not charged, " + notCharged + ", may not exceed the gain it came"
                    + " from, " + depositUse.get().gain());
        }
    }
}
