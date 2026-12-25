package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.SingularAttribute;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Takes an erased person's email out of who created and last changed each row that stays (W-689): a company event, a rate card or
 * another person's record is not theirs to delete, but names them as its author. It finds the rows through every entity that embeds
 * {@link AuditColumns}, so a table added later is covered without being listed.
 */
@Component
@RequiredArgsConstructor
class AuthorErasure {

    private final EntityManager entityManager;

    void erase(String email) {
        for (EntityType<?> entity : entityManager.getMetamodel().getEntities()) {
            for (SingularAttribute<?, ?> attribute : entity.getSingularAttributes()) {
                if (attribute.getJavaType() == AuditColumns.class) {
                    forget(email, entity.getName(), attribute.getName() + ".createdBy");
                    forget(email, entity.getName(), attribute.getName() + ".updatedBy");
                }
            }
        }
    }

    private void forget(String email, String entity, String author) {
        entityManager.createQuery("UPDATE " + entity + " e SET e." + author + " = :unknown WHERE e." + author + " = :email")
                .setParameter("unknown", AuditColumns.UNKNOWN_AUTHOR).setParameter("email", email).executeUpdate();
    }
}
