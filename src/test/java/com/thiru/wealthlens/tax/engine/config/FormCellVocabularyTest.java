package com.thiru.wealthlens.tax.engine.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.CompiledPack;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackCompiler;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackLock;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.rules.timeline.TimelineReader;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A form cell names only set-off rows and columns, other-source kinds and special rates the engine produces (W-489a3, W-351c
 * C-13): read as absent at run time, a misspelt name prints ₹0 with no reason.
 */
class FormCellVocabularyTest {

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    private static final String CELLS = "forms/itr-cells/";

    /** The year whose ITR-2 places the cells changed below; 2026-27's form does not place them yet. */
    private static final TaxYearId YEAR = TaxYearId.of(2025);

    @TempDir
    Path copy;

    @Test
    void check_whenEveryShippedYearIsChecked_findsNothing() {
        // Given
        ShippedRulePacks packs = ShippedRulePacks.compile("rulepacks", ClasspathRulePackProvider.shippedYears("rulepacks"));

        // When / Then
        packs.availableYears().forEach(year -> assertThatCode(() -> FormCellVocabulary.check(packs.load(year)))
                .doesNotThrowAnyException());
    }

    @ParameterizedTest(name = "{0}: {1} -> {2}")
    @CsvSource(delimiter = '|', value = {
        "BFLA_HOUSE_PROPERTY_2.json | \"HOUSE_PROPERTY\" | \"HOUSE_PROPERTIES\" | set-off row HOUSE_PROPERTIES",
        "BFLA_HOUSE_PROPERTY_2.json | \"HOUSE_PROPERTY\" | \"CURRENT_YEAR_LOSS\" | set-off column broughtForwardSetOff on row CURRENT_YEAR_LOSS",
        "OS_BUSINESS_TRUST.json | \"BUSINESS_TRUST\" | \"BUSINESS_TRUSTS\" | other-source kind BUSINESS_TRUSTS",
        "TAX_AT_SPECIAL_RATES.json | \"basis\": \"ALL_SPECIAL_RATES\" | \"basis\": \"SPECIAL_RATE\", \"specialRate\": \"RATE_CG_NO_SUCH\""
                + " | special rate RATE_CG_NO_SUCH"
    })
    void check_whenACellNamesWhatTheEngineNeverProduces_isRefusedNamingIt(String cell, String was, String is, String named)
            throws IOException {
        // Given — the shipped timeline with one cell's name changed
        RulePack pack = packWith(cell, was, is);

        // When / Then
        assertThatThrownBy(() -> FormCellVocabulary.check(pack))
                .isInstanceOf(PackValidationException.class)
                .hasMessageContaining(named);
    }

    @Test
    void check_whenACellReadsASpecialRateTheYearCharges_findsNothing() throws IOException {
        // Given — RATE-CG-LONG-LISTED-EQUITY is a row of RS-RATE-CG-SPECIAL
        RulePack pack = packWith("TAX_AT_SPECIAL_RATES.json", "\"basis\": \"ALL_SPECIAL_RATES\"",
                "\"basis\": \"SPECIAL_RATE\", \"specialRate\": \"RATE_CG_LONG_LISTED_EQUITY\"");

        // When / Then
        assertThatCode(() -> FormCellVocabulary.check(pack)).doesNotThrowAnyException();
    }

    private RulePack packWith(String cell, String was, String is) throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        Path target = copy.resolve(CELLS + cell);
        String content = Files.readString(target);
        if (!content.contains(was)) {
            throw new IllegalStateException(cell + " no longer holds " + was);
        }
        Files.writeString(target, content.replace(was, is));
        CompiledPack compiled = RulePackCompiler.compile(TimelineReader.read(copy), YEAR);
        Path lockFile = Path.of("src/main/resources/rulepacks/" + YEAR.label() + ".lock.json");
        RulePackLock lock = RulePackLock.read(YEAR, Files.readString(lockFile), lockFile.toString());
        return new JsonPackAssembler(lock.instruments()).assemble(YEAR, lock.layers(), compiled.files());
    }
}
