package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A demat account registered for account-level charges, as its user or the owner reads it (W-358c2, D-857). */
public record ChargeAccountResponse(String id, String email, String accountHolderId, String accountHolder, BrokerName brokerName, String dematAccountId, String planCode, LocalDate openedOn, AmcChargeFrequency amcFrequency, LocalDate lastBilledThrough, List<ChargeAccountEntity.BillingEvent> billingEvents, EntityStatus status, Optional<MaintenanceEstimate> nextFee) {

    /** The account, its holder named by {@code holderNames} (id to name, {@code AccountHolders.names}): the register keeps the name (W-502b). */
    public static ChargeAccountResponse from(ChargeAccountEntity entity, Map<String, String> holderNames, Optional<MaintenanceEstimate> nextFee) {
        return new ChargeAccountResponse(entity.getId(), entity.getEmail(), entity.getAccountHolderId(), holderNames.get(entity.getAccountHolderId()), entity.getBrokerName(), entity.getDematAccountId(), entity.getPlanCode(), entity.getOpenedOn(), entity.getAmcFrequency(), entity.getLastBilledThrough(), entity.getBillingEvents(), entity.getStatus(), nextFee);
    }
}
