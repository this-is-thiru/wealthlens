package com.thiru.wealthlens.portfolio.instrument.repository;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import java.util.Collection;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Instruments by stock code, which is their id. */
public interface InstrumentRepository extends JpaRepository<InstrumentEntity, String> {

    /** Nobody has confirmed it or said its kind; a deposit, a policy or a property has no kind to say. */
    String UNCONFIRMED = "((i.confirmedAt IS NULL OR i.kind IS NULL) AND (i.assetType IS NULL OR i.assetType IN :typesWithAKind))";

    /** Whether the code, the name or an identifier holds {@code :text}, which is in lower case; an empty text is held by every one. */
    String HOLDS_TEXT = "(LOCATE(:text, LOWER(i.stockCode)) > 0 OR LOCATE(:text, LOWER(i.name)) > 0"
            + " OR EXISTS (SELECT 1 FROM InstrumentAliasEntity a WHERE a.stockCode = i.stockCode AND LOCATE(:text, LOWER(a.value)) > 0))";

    /**
     * Those still to be confirmed first, then by stock code (W-684).
     *
     * @param text in lower case, kept where the code, the name or an identifier holds it; empty keeps every one
     * @param stockCodes read only when {@code everyCode} is false
     */
    @Query("SELECT i FROM InstrumentEntity i WHERE " + HOLDS_TEXT
            + " AND (:everyCode = TRUE OR i.stockCode IN :stockCodes) AND (:unconfirmedOnly = FALSE OR " + UNCONFIRMED + ")"
            + " ORDER BY CASE WHEN " + UNCONFIRMED + " THEN 0 ELSE 1 END, i.stockCode")
    Page<InstrumentEntity> search(@Param("text") String text, @Param("everyCode") boolean everyCode,
            @Param("stockCodes") Collection<String> stockCodes, @Param("unconfirmedOnly") boolean unconfirmedOnly,
            @Param("typesWithAKind") Set<AssetType> typesWithAKind, Pageable pageable);

    /** Those with an identifier of {@code kind} on file, by stock code (W-736). */
    @Query("SELECT i FROM InstrumentEntity i WHERE " + HOLDS_TEXT
            + " AND EXISTS (SELECT 1 FROM InstrumentAliasEntity k WHERE k.stockCode = i.stockCode AND k.kind = :kind) ORDER BY i.stockCode")
    Page<InstrumentEntity> searchHavingIdentifier(@Param("text") String text, @Param("kind") InstrumentAliasKind kind, Pageable pageable);
}
