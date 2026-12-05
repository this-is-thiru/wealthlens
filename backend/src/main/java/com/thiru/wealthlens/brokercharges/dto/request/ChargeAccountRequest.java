package com.thiru.wealthlens.brokercharges.dto.request;

import com.thiru.wealthlens.brokercharges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.brokercharges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * What a user sends to register a demat account (W-206). It names only what the user knows about the account: the email comes from
 * the token, and the billing state ({@code lastBilledThrough}, {@code billingEvents}) is the AMC run's, so a body carrying either is
 * refused as an unknown field rather than stored — a user who set it would skip every cycle up to it.
 */
// The broker and demat id key the account and name its AMC charge; the frequency picks the cycle that bills it (W-358d4)
public record ChargeAccountRequest(String accountHolderId, @NotNull BrokerName brokerName, @NotBlank String dematAccountId, String planCode,
        LocalDate openedOn, @NotNull AmcChargeFrequency amcFrequency, EntityStatus status) {

    /** The account to register for {@code email}, the caller, held by {@code holder} (the one its id names, W-502a). */
    public ChargeAccountEntity asAccount(String email, AccountHolderEntity holder) {
        ChargeAccountEntity account = new ChargeAccountEntity();
        account.setEmail(email);
        account.setAccountHolderId(holder.getId());
        account.setAccountHolder(holder.getName());
        account.setBrokerName(brokerName);
        account.setDematAccountId(dematAccountId);
        account.setPlanCode(planCode);
        account.setOpenedOn(openedOn);
        account.setAmcFrequency(amcFrequency);
        account.setStatus(status);
        return account;
    }
}
