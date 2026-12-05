package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.AccountHolderMoved;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Charge accounts and recorded charges that name an account holder, moved with it when it is renamed or merged (W-502a). */
@Component
@RequiredArgsConstructor
public class ChargeAccountHolderRows {

    private final ChargeAccountRepository chargeAccountRepository;
    private final UserChargeRepository userChargeRepository;

    @EventListener
    public void move(AccountHolderMoved moved) {
        chargeAccountRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
        userChargeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
    }
}
