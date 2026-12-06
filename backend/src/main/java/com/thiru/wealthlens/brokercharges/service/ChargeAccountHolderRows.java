package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.dto.OutsourcedTradesMoved;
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

    /** The recorded charges of the moved trades go with them (W-505a; removed by W-507). */
    @EventListener
    public void move(OutsourcedTradesMoved moved) {
        if (!moved.transactionIds().isEmpty()) {
            userChargeRepository.moveHolderOfTransactions(moved.email(), moved.fromId(), moved.toId(), moved.transactionIds());
        }
    }
}
