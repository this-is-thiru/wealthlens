package com.thiru.wealthlens.portfolio.holding.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * How many rows of one table a user, or one of their account holders, has: what a person is shown before a change that clears or
 * moves them (W-745, W-746). Counted by the entity's own {@code email} and {@code accountHolderId}, so no row is loaded.
 */
@Component
@RequiredArgsConstructor
public class RecordCounts {

    private final EntityManager entityManager;

    public long ofUser(Class<?> entity, String email) {
        return entityManager.createQuery("SELECT count(r) FROM " + entity.getName() + " r WHERE r.email = :email", Long.class)
                .setParameter("email", email).getSingleResult();
    }

    public long ofHolder(Class<?> entity, String email, String holderId) {
        return entityManager.createQuery("SELECT count(r) FROM " + entity.getName()
                        + " r WHERE r.email = :email AND r.accountHolderId = :holderId", Long.class)
                .setParameter("email", email).setParameter("holderId", holderId).getSingleResult();
    }
}
