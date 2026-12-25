package com.thiru.wealthlens.tax.engine.rules.temporal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.pack.RegimeApplicability;
import com.thiru.wealthlens.tax.engine.rules.registry.LegalStatus;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.PublicationStatus;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * What {@link RuleVersion} refuses: the instrument that introduced it is required at construction
 * (W-489e, W-351c C-12), so a loaded pack cannot hold a version with no amendment history.
 */
class RuleVersionTest {

    @Test
    void construct_whenTheAmendmentIsNull_isRejectedNamingTheField() {
        // The ordered version list IS the amendment history; a version with no amendment breaks it
        assertThatThrownBy(() -> new RuleVersion(
                Validity.Between.fromOnwards(LocalDate.of(2026, 4, 1)),
                new RegimeApplicability.AllRegimes(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                Provision.notYetVerified("Income-tax Act, 1961"),
                Provision.present("Income-tax Act, 2025", "s.202(1)"),
                null,
                LegalStatus.IN_FORCE,
                PublicationStatus.PUBLISHED,
                new Provenance(
                        URI.create("https://egazette.gov.in/WriteReadData/2025/000000.pdf"),
                        "Income-tax Act 2025",
                        LocalDate.of(2026, 9, 19),
                        VerificationLevel.SOURCE_CHECKED,
                        null)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("introducedBy");
    }
}
