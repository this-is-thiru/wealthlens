package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;

/**
 * What an estimate of the year's tax is made from (W-757): a first figure's facts without the draft's label, since no draft is kept.
 *
 * @param grossPay the year's gross pay, taken as one fully taxable component
 * @param dueDate the day the return is due
 */
public record FirstFigurePreviewRequest(Money grossPay, LocalDate dueDate) {
}
