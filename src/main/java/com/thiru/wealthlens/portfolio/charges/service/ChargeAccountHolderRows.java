package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Charge accounts and recorded charges that name an account holder, moved with it when it is merged (W-502a). Moved first, since the
 * portfolio then folds the years both holders have again from the charges on file (W-750).
 */
@Component
@RequiredArgsConstructor
public class ChargeAccountHolderRows {

    private final ChargeAccountRepository chargeAccountRepository;
    private final UserChargeRepository userChargeRepository;

    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void move(AccountHolderMoved moved) {
        chargeAccountRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        userChargeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
    }
}
