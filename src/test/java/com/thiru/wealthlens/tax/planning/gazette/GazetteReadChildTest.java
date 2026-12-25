package com.thiru.wealthlens.tax.planning.gazette;

import static com.thiru.wealthlens.tax.planning.gazette.GazetteMatcherTest.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The child's search on pages cut from real e-Gazette copies ({@code taxplanning/gazette/SOURCES.md}), in this process: what it
 * returns is what the matcher maps (W-398f). Each expectation was read by hand from the copy at W-236.
 */
class GazetteReadChildTest {

    private static final GazetteReading.Terms TERMS = new GazetteReading.Terms(
            List.of("central board of direct taxes"), List.of("income-tax act", "department of revenue"));

    @Test
    void read_whenTheFinanceActsPageNamesTheBoard_isALeadOnItsPageWithTheSection() throws IOException {
        // Given — 271439 p.72: '"Board" means the Central Board of Direct Taxes'; 'clause (9) of section 2 of the
        // Income-tax Act, 1961'
        byte[] page = fixture("finance-act-2026-cbdt-page.pdf");

        // When
        GazetteReading reading = GazetteReadChild.read(page, TERMS);

        // Then
        assertThat(reading.outcome()).isEqualTo(GazetteReading.Outcome.READ);
        assertThat(reading.page()).isEqualTo(1);
        assertThat(reading.matchedTerms()).contains("central board of direct taxes");
        assertThat(reading.sectionsCited()).contains("1961 s.2");
    }

    @Test
    void read_whenAHealthMinistryNotification_isReadAndNoLead() throws IOException {
        // Given — 271093
        byte[] copy = fixture("health-notification-271093.pdf");

        // When
        GazetteReading reading = GazetteReadChild.read(copy, TERMS);

        // Then
        assertThat(reading.outcome()).isEqualTo(GazetteReading.Outcome.READ);
        assertThat(reading.page()).isZero();
        assertThat(reading.sectionsCited()).isEmpty();
    }

    @Test
    void read_whenBytesAreNotAPdf_isUnreadableWithIText_sReason() {
        // When
        GazetteReading reading = GazetteReadChild.read("<html>not a pdf</html>".getBytes(StandardCharsets.UTF_8), TERMS);

        // Then
        assertThat(reading.outcome()).isEqualTo(GazetteReading.Outcome.UNREADABLE);
        assertThat(reading.reason()).isNotBlank();
    }
}
