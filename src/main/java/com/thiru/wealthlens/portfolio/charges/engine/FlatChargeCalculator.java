package com.thiru.wealthlens.portfolio.charges.engine;

import static com.thiru.wealthlens.portfolio.charges.engine.ChargeAmounts.amount;
import static com.thiru.wealthlens.portfolio.charges.engine.ChargeAmounts.requireNonNegative;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/**
 * A fixed amount per chargeable event, whatever the trade's size.
 *
 * <p>A zero here is a real rate rather than a missing one — a discount broker's delivery brokerage
 * genuinely is nothing, and the rule says so explicitly.
 */
@Component
public class FlatChargeCalculator implements ChargeCalculator {

    @Override
    public ChargeBasis basis() {
        return ChargeBasis.FLAT;
    }

    @Override
    public BigDecimal compute(ChargeRule rule, ChargeContext context, ChargeAccumulator accumulator) {
        return requireNonNegative(rule, "flat amount", amount(rule.getFlatAmount()));
    }
}
