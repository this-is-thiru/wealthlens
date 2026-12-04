package com.thiru.wealthlens.taxengine.input;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import java.util.Arrays;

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
 * @param transferDate the date of the original asset's transfer
 * @param newAssetOn when the new house was bought, or built
 * @param event what happened this year
 * @param eventOn when it happened: the other house's purchase or construction, or the new house's transfer
 * @param notCharged the capital gains the earlier year did not charge on the basis of the new house's cost
 * @param assetKind the original asset's kind, such as {@code EQUITY}
 * @param sttOnAcquisition what the records said of securities transaction tax on the original asset's buy, such as
 *     {@code PAID}
 * @param sttOnTransfer what they said of it on the original asset's sale
 * @param acquisitionMode how the original asset was acquired, such as {@code PURCHASE}
 */
public record HouseReinvestmentChargeBack(
        LocalDate transferDate,
        LocalDate newAssetOn,
        Event event,
        LocalDate eventOn,
        Money notCharged,
        String assetKind,
        String sttOnAcquisition,
        String sttOnTransfer,
        String acquisitionMode) {

    /** What happened after the exemption was allowed. */
    public enum Event {
        /** Another residential house bought. */
        OTHER_HOUSE_PURCHASED,
        /** Another residential house built. */
        OTHER_HOUSE_CONSTRUCTED,
        /** The new house transferred. */
        NEW_HOUSE_TRANSFERRED
    }

    public HouseReinvestmentChargeBack {
        if (Arrays.asList(transferDate, newAssetOn, event, eventOn, notCharged).contains(null)) {
            throw new IllegalArgumentException("A charge-back needs the transfer's date, the new house's date, the event,"
                    + " its date and the amount not charged");
        }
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
}
