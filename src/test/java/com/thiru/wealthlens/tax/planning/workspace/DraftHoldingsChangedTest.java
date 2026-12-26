package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** W-586g g3 (D-1474 C5, plan test 6): backward compatibility of {@code holdings_changed} JSON without {@code resets}. */
class DraftHoldingsChangedTest {

    private final DraftHoldingsChangedConverter converter = new DraftHoldingsChangedConverter();

    @Test
    void convertToEntityAttribute_whenLegacyJsonHasNoResets_readsEmptyResetsAndAppendsLaterReset() {
        // Given — JSON stored before W-586g g3: only since, accountHolderId, correctionIds
        String legacyJson = """
                {"since":"2026-03-10T10:00:00","accountHolderId":"holder-1","correctionIds":["corr-1"]}""";

        // When — deserialized by the JPA column converter
        DraftHoldingsChanged loaded = converter.convertToEntityAttribute(legacyJson);

        // Then — resets reads back empty
        assertThat(loaded).isNotNull();
        assertThat(loaded.since()).isEqualTo(LocalDateTime.of(2026, 3, 10, 10, 0));
        assertThat(loaded.accountHolderId()).isEqualTo("holder-1");
        assertThat(loaded.correctionIds()).containsExactly("corr-1");
        assertThat(loaded.resets()).isEmpty();

        // And — a later reset appends one entry while keeping since and correctionIds
        FilingDraft draft = new FilingDraft();
        draft.setHoldingsChanged(loaded);
        LocalDateTime resetAt = LocalDateTime.of(2026, 3, 12, 15, 30);
        draft.recordHoldingsReset(resetAt, "holder-1", BrokerName.ZERODHA);

        DraftHoldingsChanged updated = draft.getHoldingsChanged();
        assertThat(updated.since()).isEqualTo(LocalDateTime.of(2026, 3, 10, 10, 0));
        assertThat(updated.accountHolderId()).isEqualTo("holder-1");
        assertThat(updated.correctionIds()).containsExactly("corr-1");
        assertThat(updated.resets()).containsExactly(new DraftHoldingsChanged.Reset(BrokerName.ZERODHA, resetAt));
        assertThat(updated.merges()).isEmpty();

        // And — a later merge is added beside them
        draft.recordHoldersMerged(resetAt, "holder-1", "holder-2");
        assertThat(draft.getHoldingsChanged()).isEqualTo(new DraftHoldingsChanged(updated.since(), "holder-1", List.of("corr-1"),
                updated.resets(), List.of(new DraftHoldingsChanged.Merge("holder-2", resetAt))));
    }
}
