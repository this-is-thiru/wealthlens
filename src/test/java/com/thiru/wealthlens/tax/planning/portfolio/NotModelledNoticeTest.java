package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.CompiledPack;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackCompiler;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackLock;
import com.thiru.wealthlens.tax.engine.rules.timeline.TimelineReader;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The notice {@code RS-CG-NOT-MODELLED}'s rows file on a bucket they reach (W-088g4, D-432). W-088g6b built the last
 * provision the set named, so no shipped row is left; a test-only row, a copy of the deleted
 * {@code CG-NOT-MODELLED-STAMPDUTY} written into a copy of the timeline, keeps the notice proven for the next provision
 * placed there. A provision that could raise the tax makes the figure provisional; one that could only lower it does not.
 */
class NotModelledNoticeTest {

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    private static final Path ROW = Path.of("src/test/resources/taxplanning/not-modelled-test-row.json");

    private static final RuleId TEST_ROW = new RuleId("CG-NOT-MODELLED-TEST");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    private Path copy;

    @ParameterizedTest(name = "TY {0}, {1} -> {2}")
    @CsvSource({"2025, MAY_RAISE, ACTION_REQUIRED", "2026, MAY_RAISE, ACTION_REQUIRED", "2026, MAY_LOWER, ATTENTION"})
    void evaluate_whenANotModelledRowReachesALandSale_filesItsNoticeNamingBothActs(int year, String effect,
            Severity expected) throws IOException {
        // Given — the test row, reaching land, in a copy of the shipped timeline
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = packWithTestRow(taxYear, effect);

        // When — a plot bought 2015-06-01 and sold five months into the year, its stamp duty value equal to its price
        NodeResult result = run(pack, taxYear);

        // Then — one notice, on the row, naming the provision in both Acts
        List<Notice> notices = result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .filter(notice -> notice.relatedRules().contains(TEST_ROW)).toList();
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.severity()).isEqualTo(expected);
            assertThat(notice.message()).contains("Not applied yet: a test-only provision")
                    .contains("2025 s.78(1)").contains("1961 s.50C(1)");
        });
    }

    private RulePack packWithTestRow(TaxYearId taxYear, String effect) throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        Files.writeString(copy.resolve("law/rules/CG-NOT-MODELLED-TEST.json"),
                Files.readString(ROW).replace("\"MAY_RAISE\"", "\"" + effect + "\""));
        Path catalogueFile = copy.resolve("content/claim-catalogue.json");
        ObjectNode catalogue = (ObjectNode) MAPPER.readTree(Files.readString(catalogueFile));
        ((ArrayNode) catalogue.get("notAClaim")).addObject().put("rule", TEST_ROW.value())
                .put("because", "NOT_A_DEDUCTION_OR_EXEMPTION");
        Files.writeString(catalogueFile, MAPPER.writeValueAsString(catalogue));
        CompiledPack compiled = RulePackCompiler.compile(TimelineReader.read(copy), taxYear);
        Path lockFile = Path.of("src/main/resources/rulepacks/" + taxYear.label() + ".lock.json");
        RulePackLock lock = RulePackLock.read(taxYear, Files.readString(lockFile), lockFile.toString());
        return new JsonPackAssembler(lock.instruments()).assemble(taxYear, lock.layers(), compiled.files());
    }

    private static NodeResult run(RulePack pack, TaxYearId taxYear) {
        BucketFacts facts = new BucketFacts("LAND_OR_BUILDING", "UNKNOWN", "UNKNOWN", "PURCHASE", Optional.empty(),
                LocalDate.of(2015, 6, 1), taxYear.startsOn().plusMonths(5), SideVenue.UNRECORDED, SideVenue.UNRECORDED,
                Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput.Bucket land = new CapitalGainsInput.Bucket(Money.of("4000000"), Money.of("1000000"), List.of(),
                facts, Optional.of(Money.of("4000000")), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                CapitalGainsHarness.inputOf(land), plain.filing());
        return NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }
}
