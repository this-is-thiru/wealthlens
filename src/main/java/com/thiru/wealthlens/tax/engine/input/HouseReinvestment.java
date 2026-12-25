package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A long-term capital gain put into a residential house, as the taxpayer enters it for the exemption from the charge
 * (2025 s.86; 1961 s.54F; D-248, W-088i).
 *
 * <p>Everything the exemption needs that the original transfer does not carry arrives here, because nothing else
 * knows it: {@code portfolio} records the disposal, not what was done with the money. Which buckets the exemption
 * reaches, over what periods the new house must be bought or built, and the most of its cost that counts, are the rule
 * data's ({@code CG-EXEMPT-RESIDENTIAL-HOUSE}); this record carries the facts alone, entered once per transfer.
 *
 * <p>The counts of other houses are the entry's. Whether their income is chargeable under the head "Income from house
 * property" — the condition each limb of the bar carries (2025 s.86(5); 1961 s.54F(1) proviso) — is a fact no record
 * in this engine holds, so the entry states it by counting the houses it is true of.
 *
 * <p>Money deposited under the capital gains account scheme before the return stands beside what was already spent on the
 * house as its cost (2025 s.86(2), (3); 1961 s.54F(4); W-088i2, D-1551). Whether a deposit was made in time is the rule
 * data's to say; the record carries its date.
 *
 * @param transferDate the date of the original transfer this reinvestment answers; every bucket of that date a row
 *     reaches is measured with it, together (W-088i5)
 * @param newAssetOn when the new house was bought, or built; empty where it has not been yet, and then a deposit is needed
 * @param constructed whether the new house was built rather than bought — the two limbs have different periods
 * @param newAssetCost what the new house cost; beside a deposit, only what was spent on it before the return, never what the
 *     deposit itself paid
 * @param otherHousesOwned other residential houses owned on the transfer date, besides the new house, whose income is
 *     chargeable under house property
 * @param otherHousesAcquired other residential houses bought or built within the periods the law sets around the
 *     transfer, besides the new house, whose income is chargeable under house property
 * @param deposits what was deposited for the new house, with dates; an entry stored before W-088i2 has none
 */
public record HouseReinvestment(
        LocalDate transferDate,
        Optional<LocalDate> newAssetOn,
        boolean constructed,
        Money newAssetCost,
        int otherHousesOwned,
        int otherHousesAcquired,
        List<Deposit> deposits) {

    /** One deposit under the capital gains account scheme. */
    public record Deposit(LocalDate depositedOn, Money amount) {

        public Deposit {
            if (depositedOn == null || amount == null || !amount.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("A deposit for a new house needs its date and an amount above nil, but"
                        + " was " + amount + " on " + depositedOn);
            }
        }
    }

    public HouseReinvestment {
        newAssetOn = newAssetOn == null ? Optional.empty() : newAssetOn;
        deposits = deposits == null ? List.of() : List.copyOf(deposits);
        if (transferDate == null || newAssetCost == null) {
            throw new IllegalArgumentException("A reinvestment needs the original transfer's date and the new house's cost");
        }
        if (newAssetOn.isEmpty() && deposits.isEmpty()) {
            throw new IllegalArgumentException("A reinvestment needs the new house's date, or a deposit made for one");
        }
        if (newAssetCost.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("The new house's cost may not be negative: " + newAssetCost);
        }
        if (otherHousesOwned < 0 || otherHousesAcquired < 0) {
            throw new IllegalArgumentException("Counts of other houses may not be negative, but were "
                    + otherHousesOwned + " owned and " + otherHousesAcquired + " acquired");
        }
    }
}
