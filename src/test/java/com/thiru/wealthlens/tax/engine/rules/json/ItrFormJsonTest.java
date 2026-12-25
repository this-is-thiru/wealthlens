package com.thiru.wealthlens.tax.engine.rules.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A year's {@code forms/itr-forms.json} is read form by form, and a malformed form is refused where it lies (W-090b). */
class ItrFormJsonTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PATH = "forms/itr-forms.json";
    private static final String PROVENANCE = "{\"sourceUrl\": \"https://example.invalid/w-090b\","
            + " \"sourceDescription\": \"Synthetic\", \"accessedOn\": \"2026-11-09\","
            + " \"verificationLevel\": \"UNVERIFIED\", \"whatToCheck\": \"nothing\"}";

    private static String form(String id, String appliesTo) {
        return "{\"id\": \"" + id + "\", \"displayName\": \"Synthetic\", \"cascadeOrder\": 1,"
                + " \"appliesTo\": [" + appliesTo + "], \"returnKinds\": [\"SYN_ORIGINAL\"],"
                + " \"furnishing\": [{\"manner\": \"SYN_ELECTRONIC\", \"provenance\": " + PROVENANCE + "}],"
                + " \"provenance\": " + PROVENANCE + "}";
    }

    private static JsonNode forms(String... forms) {
        return MAPPER.readTree("{\"forms\": [" + String.join(",", forms) + "]}");
    }

    @Test
    void forms_whenOptionalListsAreAbsent_readsThemAsEmpty() {
        // Given / When
        var forms = ItrFormJson.forms(forms(form("SYN-1", "\"INDIVIDUAL\"")), PATH);

        // Then
        var form = forms.get(new ItrFormCode("SYN-1"));
        assertThat(form.positiveConditions()).isEmpty();
        assertThat(form.bars()).isEmpty();
        assertThat(form.excludes()).isEmpty();
        assertThat(form.furnishing().getFirst().conditions()).isEmpty();
    }

    @Test
    void forms_whenAPersonTypeIsUnknown_refusesNamingTheForm() {
        assertThatThrownBy(() -> ItrFormJson.forms(forms(form("SYN-1", "\"FIRM\"")), PATH))
                .isInstanceOf(PackValidationException.class)
                .hasMessageContaining("forms/itr-forms.json.forms[0] (SYN-1).appliesTo contains \"FIRM\"");
    }

    @Test
    void forms_whenAFormIsDefinedTwice_refuses() {
        assertThatThrownBy(() -> ItrFormJson.forms(
                        forms(form("SYN-1", "\"INDIVIDUAL\""), form("SYN-1", "\"HUF\"")), PATH))
                .isInstanceOf(PackValidationException.class)
                .hasMessageContaining("forms/itr-forms.json defines form SYN-1 twice");
    }

    private static JsonNode cell(String source) {
        return MAPPER.readTree("{\"code\": \"SYN_CELL\", \"label\": \"Synthetic\", \"source\": " + source + "}");
    }

    @Test
    void cell_whenFromRulesSaysNothingOfRowsNotApplying_readsThemAsUnavailable() {
        // When
        var cell = ItrFormJson.cell(cell("{\"type\": \"FromRules\", \"rules\": [\"OS-INTEREST\"]}"), PATH);

        // Then — every cell placed before W-258a keeps its meaning
        assertThat(cell.source()).isEqualTo(new FieldSource.FromRules(
                List.of(new RuleId("OS-INTEREST")), Optional.empty(),
                FieldSource.FromRules.NoneApplied.UNAVAILABLE));
    }

    @Test
    void cell_whenFromRulesSaysRowsNotApplyingAreNil_readsItsWord() {
        // When
        var cell = ItrFormJson.cell(cell("{\"type\": \"FromRules\", \"rules\": [\"OS-INTEREST\"], \"kind\": \"RELIEF\","
                + " \"noneApplied\": \"NIL\"}"), PATH);

        // Then
        assertThat(((FieldSource.FromRules) cell.source()).noneApplied()).isEqualTo(FieldSource.FromRules.NoneApplied.NIL);
    }

    @Test
    void cell_whenNoneAppliedIsUnknown_refusesNamingTheCell() {
        assertThatThrownBy(() -> ItrFormJson.cell(cell("{\"type\": \"FromRules\", \"rules\": [\"OS-INTEREST\"],"
                        + " \"noneApplied\": \"ZERO\"}"), PATH))
                .isInstanceOf(PackValidationException.class)
                .hasMessageContaining("SYN_CELL");
    }

    @Test
    void cell_whenItReadsADeclaration_namesTheQuestion() {
        // When
        var cell = ItrFormJson.cell(cell("{\"type\": \"FromDeclaration\", \"code\": \"NET_AGRICULTURAL_INCOME\"}"), PATH);

        // Then
        assertThat(cell.source()).isEqualTo(new FieldSource.FromDeclaration(new DeclarationCode("NET_AGRICULTURAL_INCOME")));
    }
}
