package com.thiru.wealthlens.tax.engine.rules.timeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Invariant I27 / test T23-1 (property P3): the timeline's content — the section catalogue, the Acts' section lists,
 * the coverage register and the trace lines' explanations — changes no number. Every text in it is rewritten, or the
 * whole of {@code content/} removed, and each shipped year compiles to the same pack but for the content layer's own
 * files, {@code content/explanations.json} (W-116, D-671) and {@code content/claim-catalogue.json} (W-117a, D-699): every law, exec and forms file and every rule checksum stays,
 * so the engine reads exactly what it read before (W-146). The same holds for {@code forms/} (W-090c2, D-529): a form's texts, limits and ages are rewritten, or
 * the whole layer removed, and only {@code forms/itr-forms.json} moves — every law, exec and content file and every
 * rule checksum stays, so no figure can.
 */
class ContentPerturbationTest {

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The fields a content file or entry is named by — an explanation by its rule (W-116), a reason's sentence by its
     * code (W-327a); all else is text.
     */
    private static final Set<String> IDENTITY = Set.of("key", "act", "rule", "code");

    /**
     * The claim catalogue's fields that are codes from closed sets or links, not text (W-117a), with {@code covers}, a
     * list of rule ids (W-117b), and the coverage lists' rule ids and reasons (W-117d): rewriting one would be refused as
     * an unknown code before any text could be shown to
     * change nothing.
     */
    private static final Set<String> CLAIM_CODES = Set.of("section", "channel", "chapterViiiPart", "ifMissingFromForm16",
            "actor", "by", "whom", "from", "recordedAs", "presence", "covers", "allowedBy", "notYetCatalogued", "because",
            "moneyUse");

    private static final String CONTENT_FILE = "content/explanations.json";

    private static final String CLAIM_CATALOGUE_FILE = "content/claim-catalogue.json";

    /** A form's free texts, and the values its conditions compare: what a form may change without breaking its row. */
    private static final Set<String> FORM_TEXTS = Set.of("_note", "displayName", "reason", "sourceDescription", "label",
            "guidance");

    private static final Set<String> FORM_LIMITS = Set.of("limit", "years");

    private static final String FORMS_FILE = "forms/itr-forms.json";

    @TempDir
    Path copy;

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compile_whenEveryContentTextIsRewritten_compilesTheSamePack(int year) throws IOException {
        // Given
        TaxYearId taxYear = TaxYearId.of(year);
        CompiledPack shipped = RulePackCompiler.compile(TimelineReader.read(TIMELINE), taxYear);
        Path root = timelineCopy();
        int rewritten = rewriteContent(root);

        // When
        CompiledPack perturbed = RulePackCompiler.compile(TimelineReader.read(root), taxYear);

        // Then — the rewrite reached every content file and the explanations reached the content layer; no other compiled
        // file or rule checksum moved
        assertThat(rewritten).isGreaterThan(60);
        assertThat(withoutContent(perturbed)).isEqualTo(withoutContent(shipped));
        assertThat(perturbed.files().get(CONTENT_FILE)).isNotEqualTo(shipped.files().get(CONTENT_FILE));
        assertThat(perturbed.files().get(CLAIM_CATALOGUE_FILE)).isNotEqualTo(shipped.files().get(CLAIM_CATALOGUE_FILE));
        assertThat(perturbed.ruleChecksums()).isEqualTo(shipped.ruleChecksums());
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compile_whenTheContentDirectoryIsRemoved_compilesTheSamePack(int year) throws IOException {
        // Given
        TaxYearId taxYear = TaxYearId.of(year);
        CompiledPack shipped = RulePackCompiler.compile(TimelineReader.read(TIMELINE), taxYear);
        Path root = timelineCopy();
        try (Stream<Path> content = Files.walk(root.resolve("content"))) {
            for (Path file : content.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }

        // When
        CompiledPack withoutContent = RulePackCompiler.compile(TimelineReader.read(root), taxYear);

        // Then — only the content layer's file moved
        assertThat(withoutContent(withoutContent)).isEqualTo(withoutContent(shipped));
        assertThat(withoutContent.ruleChecksums()).isEqualTo(shipped.ruleChecksums());
    }

@ParameterizedTest(name = "TY {0}")
@ValueSource(ints = {2025, 2026})
void compile_whenEveryFormTextAndLimitIsRewritten_movesOnlyTheFormsFile(int year) throws IOException {
    // Given
    TaxYearId taxYear = TaxYearId.of(year);
    CompiledPack shipped = RulePackCompiler.compile(TimelineReader.read(TIMELINE), taxYear);
    Path root = timelineCopy();
    int rewritten = rewriteForms(root);

    // When
    CompiledPack perturbed = RulePackCompiler.compile(TimelineReader.read(root), taxYear);

    // Then — the three shipped forms (and every cell their schedules place, W-092) were rewritten, and nothing outside the
    // forms layer moved
    assertThat(rewritten).isEqualTo(3);
    assertThat(withoutForms(perturbed)).isEqualTo(withoutForms(shipped));
    assertThat(perturbed.ruleChecksums()).isEqualTo(shipped.ruleChecksums());
    if (year == 2026) {
        assertThat(perturbed.files().get(FORMS_FILE)).isNotEqualTo(shipped.files().get(FORMS_FILE));
    }
}

@ParameterizedTest(name = "TY {0}")
@ValueSource(ints = {2025, 2026})
void compile_whenTheFormsDirectoryIsRemoved_movesOnlyTheFormsFile(int year) throws IOException {
    // Given
    TaxYearId taxYear = TaxYearId.of(year);
    CompiledPack shipped = RulePackCompiler.compile(TimelineReader.read(TIMELINE), taxYear);
    Path root = timelineCopy();
    try (Stream<Path> forms = Files.walk(root.resolve("forms"))) {
        for (Path file : forms.sorted(Comparator.reverseOrder()).toList()) {
            Files.delete(file);
        }
    }

    // When
    CompiledPack withoutForms = RulePackCompiler.compile(TimelineReader.read(root), taxYear);

    // Then
    assertThat(withoutForms(withoutForms)).isEqualTo(withoutForms(shipped));
    assertThat(withoutForms.ruleChecksums()).isEqualTo(shipped.ruleChecksums());
}

private static Map<String, String> withoutForms(CompiledPack pack) {
    return without(pack, FORMS_FILE);
}

private static Map<String, String> withoutContent(CompiledPack pack) {
    Map<String, String> files = without(pack, CONTENT_FILE);
    files.remove(CLAIM_CATALOGUE_FILE);
    return files;
}

private static Map<String, String> without(CompiledPack pack, String file) {
    Map<String, String> files = new TreeMap<>(pack.files());
    files.remove(file);
    return files;
}

/**
 * Rewrites every forms-layer file's texts — each form's and each cell's — and moves every limit and age by one; returns
 * the form files rewritten.
 */
private static int rewriteForms(Path root) throws IOException {
    int count = 0;
    try (Stream<Path> files = Files.walk(root.resolve("forms"))) {
        for (Path file : files.filter(Files::isRegularFile).toList()) {
            JsonNode node = MAPPER.readTree(Files.readString(file));
            rewriteForm(node);
            Files.writeString(file, MAPPER.writeValueAsString(node));
            if (file.getParent().getFileName().toString().equals("itr-forms")) {
                count++;
            }
        }
    }
    return count;
}

private static void rewriteForm(JsonNode node) {
    if (node instanceof ObjectNode object) {
        for (String name : Set.copyOf(object.propertyNames())) {
            JsonNode value = object.get(name);
            if (FORM_TEXTS.contains(name) && value.isString()) {
                object.put(name, value.asString() + " (rewritten)");
            } else if (FORM_LIMITS.contains(name) && value.isInt()) {
                object.put(name, value.asInt() + 1);
            } else if (FORM_LIMITS.contains(name) && value.isString()) {
                object.put(name, value.asString() + "1");
            } else {
                rewriteForm(value);
            }
        }
    } else if (node instanceof ArrayNode array) {
        array.forEach(ContentPerturbationTest::rewriteForm);
    }
}

    /** Appends to every string under {@code content/} except the identity fields; returns the files rewritten. */
    private static int rewriteContent(Path root) throws IOException {
        int count = 0;
        try (Stream<Path> files = Files.walk(root.resolve("content"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                JsonNode node = MAPPER.readTree(Files.readString(file));
                rewrite(node);
                Files.writeString(file, MAPPER.writeValueAsString(node));
                count++;
            }
        }
        return count;
    }

    private static void rewrite(JsonNode node) {
        if (node instanceof ObjectNode object) {
            for (String name : Set.copyOf(object.propertyNames())) {
                JsonNode value = object.get(name);
                boolean named = IDENTITY.contains(name) || CLAIM_CODES.contains(name);
                if (named && !value.isObject()) {
                    continue;
                }
                if (value.isString()) {
                    object.put(name, value.asString() + " (rewritten)");
                } else {
                    rewrite(value);
                }
            }
        } else if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode value = array.get(i);
                if (value.isString()) {
                    array.set(i, value.asString() + " (rewritten)");
                } else {
                    rewrite(value);
                }
            }
        }
    }

    private Path timelineCopy() throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        return copy;
    }
}
