package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Serialises the writes of one holding key inside the caller's transaction (W-547, a step of W-540m's per-key lock): a
 * PostgreSQL transaction-scoped advisory lock, released when the transaction commits or rolls back. Two trades of the same key
 * then run one after the other, so the late-trade rebuild (d2c) cannot read, delete and re-save the key's lots while another
 * trade of that key inserts one — which lost a unit. Different keys still trade at once.
 */
@Service
@RequiredArgsConstructor
public class HoldingKeyLock {

    private final EntityManager entityManager;
    private final ImportFileReads importFileReads;

    /** Takes the key's lock; it is held until the caller's transaction ends. */
    public void holdFor(HoldingKey key) {
        importFileReads.hold(key, () -> hold(key.email() + '|' + key.stockCode() + '|' + key.brokerName() + '|' + key.accountHolderId()));
    }

    /** Serializes discovery and application of one action, including when no holder is reached. */
    public void holdForAction(String email, BrokerName brokerName, String actionId) {
        hold("corporate-action|" + email + '|' + brokerName + '|' + actionId);
    }

    private void hold(String key) {
        entityManager.createNativeQuery("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))) key_lock")
                .setParameter("key", key)
                .getSingleResult();
    }
}
