package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Charge accounts and recorded charges that name an account holder, moved with it when it is merged (W-502a). */
@Component
@RequiredArgsConstructor
public class ChargeAccountHolderRows {

    private final ChargeAccountRepository chargeAccountRepository;
    private final UserChargeRepository userChargeRepository;

    @EventListener
    public void move(AccountHolderMoved moved) {
        chargeAccountRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        userChargeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
    }
}
