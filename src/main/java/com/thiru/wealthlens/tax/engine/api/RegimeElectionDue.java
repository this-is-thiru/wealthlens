package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Optional;

/**
 * A regime the person may move to from the one that applies with nothing done — by opting out of the default, or by withdrawing
 * an earlier choice (W-082e) — when that must be done by and what it is worth (W-114b C2a, D-667): the
 * year's pack states how and by when ({@code ElectionProtocol}); the bills are the regime comparison's, before credits.
 *
 * @param regime the regime moved to
 * @param withdraws the regime whose earlier choice the move withdraws; empty where it is an opting out
 * @param by the deadline resolved to a date; empty where the protocol sets none of its own ({@code WithTheReturn},
 *     {@code NoDeadline})
 * @param vehicle where this taxpayer records the choice, {@code IN_THE_RETURN} or {@code PRESCRIBED_FORM}
 * @param form the prescribed form's number, where the vehicle is a form
 * @param standingBill the bill of the regime that applies with nothing done
 * @param bill this regime's bill
 */
public record RegimeElectionDue(String regime, Optional<String> withdraws, Optional<LocalDate> by, String vehicle, Optional<String> form,
        Money standingBill, Money bill) {
}
