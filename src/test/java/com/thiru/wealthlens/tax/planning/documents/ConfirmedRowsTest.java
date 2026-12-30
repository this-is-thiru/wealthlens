package com.thiru.wealthlens.tax.planning.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.planning.documents.ConfirmationRefusal.Reason;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParserRun;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Each line of a reading that a confirmation cannot take, refused by its path and the reason (W-893). */
class ConfirmedRowsTest {

    private static final CertificateLayout LAYOUT = new CertificateLayout(new CertificateCode("FORM_130"), "T", List.of(),
            List.of(line("amount", "AMOUNT"), line("flag", "YES_NO"), line("period", "PERIOD"), line("heading", "NONE")), List.of(),
            new CertificateLayout.PrintedChecks(List.of(), List.of(), List.of()), "synthetic");
    /** One line read, "name"; the layout's others were not. */
    private static final ParseAttempt READING = new ParseAttempt("attempt", "document", new ParserRun("FORM_130", "1",
            LocalDateTime.parse("2027-06-01T09:01:00"), LocalDateTime.parse("2027-06-01T09:02:00")), ParseOutcome.PARTIAL,
            List.of(new ExtractedField("name", Optional.of("Asha"), Optional.of(new ExtractedValue.TextRead("Asha")), 1, Optional.empty(),
                    Optional.empty())), List.of(), List.of());

    private static CertificateLayout.PrintedLine line(String path, String kind) {
        return new CertificateLayout.PrintedLine(path, Optional.empty(), path, kind, List.of(), false, 1, Optional.empty());
    }

    private static Object refusalOf(ConfirmationRequest request) {
        return catchThrowableOfType(ExplainedRefusalException.class, () -> ConfirmedRows.accepted(READING, LAYOUT, request)).getFacts();
    }

    private static ConfirmationRefusal at(String line, Reason reason) {
        return new ConfirmationRefusal(reason, Optional.of(line));
    }

    @ParameterizedTest
    @CsvSource({"amount, nine lakh, NOT_AN_AMOUNT", "flag, perhaps, NOT_YES_OR_NO", "period, 2026-04-01, NOT_A_PERIOD",
            "period, 2026-04-01/March, NOT_A_PERIOD", "heading, anything, LINE_NOT_WRITABLE", "elsewhere, anything, LINE_NOT_WRITABLE"})
    void accepted_whenACorrectionDoesNotFitItsLine_namesTheLineAndTheReason(String line, String written, Reason reason) {
        // When / Then
        assertThat(refusalOf(new ConfirmationRequest("attempt", List.of(), Map.of(line, written), List.of()))).isEqualTo(at(line, reason));
    }

    @Test
    void accepted_whenALineWasNotReadOrIsTakenTwice_namesTheLineAndTheReason() {
        // When / Then
        assertThat(refusalOf(new ConfirmationRequest("attempt", List.of("amount"), Map.of(), List.of()))).isEqualTo(at("amount", Reason.LINE_NOT_READ));
        assertThat(refusalOf(new ConfirmationRequest("attempt", List.of(), Map.of(), List.of("amount")))).isEqualTo(at("amount", Reason.LINE_NOT_READ));
        assertThat(refusalOf(new ConfirmationRequest("attempt", List.of("name"), Map.of("name", "Asha Rao"), List.of())))
                .isEqualTo(at("name", Reason.ACCEPTED_AND_CORRECTED));
    }
}
