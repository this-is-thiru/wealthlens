package com.thiru.wealthlens.tax.engine.rules.timeline;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.catalogue.SectionCatalogue;
import com.thiru.wealthlens.tax.engine.rules.coverage.CoverageRegister;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A key no reader knows, written into one file of every timeline directory, stops the pack from loading and is named
 * (W-489a2, W-351c C-9): read as absent, a misspelt optional key would take its default and change a figure.
 */
class UnknownKeyTest {

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final TaxYearId YEAR = TaxYearId.of(2026);

    @TempDir
    Path copy;

    @ParameterizedTest(name = "{0} at {1}")
    @CsvSource({
        "law/rules/PERQ-CAR-CHAUFFEUR.json, ''",
        "law/rules/PERQ-CAR-CHAUFFEUR.json, versions.*",
        "law/rules/PERQ-CAR-CHAUFFEUR.json, versions.*.cap",
        "law/regimes/FIRST_SCHEDULE_RATES.json, ''",
        "law/disallowances/DIS-NEW-TAX-REGIME-NO-EXEMPTION.json, versions.*",
        "law/rule-sets.json, ruleSets.0",
        "exec/components/ANNUITY_PLAN.json, ''",
        "exec/funds/APPROVED_SUPERANNUATION_FUND.json, ''",
        "exec/declarations/AGRICULTURAL_INCOME.json, ''",
        "forms/itr-forms/ITR-1.json, versions.*",
        "forms/itr-cells/AGGREGATE_INCOME.json, ''",
        "forms/certificates/FORM_130.json, versions.*",
        "content/sections/SEC-ADVANCE-TAX-COMPUTATION.json, ''",
        "content/claim-catalogue.json, ''",
        "content/claim-catalogue.json, entries.0",
        "content/explanations.json, ''",
        "content/coverage.json, sections.0",
        "content/acts/INCOME_TAX_ACT_2025.json, sections.0"
    })
    void load_whenAFileHoldsAKeyNoReaderKnows_isRefusedNamingTheKey(String file, String where) throws IOException {
        // Given — the shipped timeline, with one key no reader knows
        copyTimeline();
        Path target = copy.resolve(file);
        JsonNode root = MAPPER.readTree(Files.readString(target));
        List<ObjectNode> written = objectsAt(root, where.isEmpty() ? List.of() : List.of(where.split("\\.")));
        written.forEach(node -> node.put("zzUnknown", 1));
        Files.writeString(target, MAPPER.writeValueAsString(root));

        // When / Then
        assertThatThrownBy(this::loadEverything)
                .isInstanceOf(PackValidationException.class)
                .hasMessageContaining("unknown property zzUnknown");
    }

    /** What the app reads from a timeline: the compiled year, its assembled pack, the catalogues and the register. */
    private void loadEverything() throws IOException {
        Timeline timeline = TimelineReader.read(copy);
        CompiledPack compiled = RulePackCompiler.compile(timeline, YEAR);
        Path lockFile = Path.of("src/main/resources/rulepacks/" + YEAR.label() + ".lock.json");
        RulePackLock lock = RulePackLock.read(YEAR, Files.readString(lockFile), lockFile.toString());
        new JsonPackAssembler(lock.instruments()).assemble(YEAR, lock.layers(), compiled.files());
        SectionCatalogue.of(timeline);
        CoverageRegister.of(timeline).verify(timeline);
    }

    private static List<ObjectNode> objectsAt(JsonNode node, List<String> steps) {
        if (steps.isEmpty()) {
            return List.of((ObjectNode) node);
        }
        List<String> rest = steps.subList(1, steps.size());
        String step = steps.getFirst();
        if (step.equals("*")) {
            return node.valueStream().flatMap(child -> objectsAt(child, rest).stream()).toList();
        }
        JsonNode child = node.isArray() ? node.get(Integer.parseInt(step)) : node.get(step);
        return objectsAt(child, rest);
    }

    private void copyTimeline() throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
    }
}
