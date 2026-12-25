package com.thiru.wealthlens.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleName;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameStartingWith;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.taxengine.rules.generated.RuleIds;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.RuleId;
import com.thiru.wealthlens.taxengine.rules.pack.RegimeApplicability;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The conventions documented in CLAUDE.md, made executable.
 *
 * <p>These previously relied on review to enforce. Spring Modulith already verifies module
 * boundaries ({@code WealthLensModulithTest}); this covers the layering and injection rules
 * it does not.
 */
@AnalyzeClasses(
        packages = "com.thiru.wealthlens",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final Set<String> GENERIC_NAMES_BEFORE_W045A = Set.of(
            "AuthHelper", "ParserUtil", "DoubleUtil",
            "ChargeRecordingGatewayImpl", "UserDetailsServiceImpl", "UserDetailsImpl",
            "AssetRequestParserImpl");

    private static final DescribedPredicate<JavaClass> GRANDFATHERED_GENERIC_NAMES =
            DescribedPredicate.describe(
                    "named before W-045a " + GENERIC_NAMES_BEFORE_W045A,
                    javaClass -> GENERIC_NAMES_BEFORE_W045A.contains(javaClass.getSimpleName()));

    private static final DescribedPredicate<JavaClass> SHARED_T_PREFIXED_UTILITIES =
            DescribedPredicate.describe(
                    "a T-prefixed utility in shared.util (CLAUDE.md, Conventions)",
                    javaClass -> javaClass.getPackageName().startsWith("com.thiru.wealthlens.shared.util")
                            && javaClass.getSimpleName().startsWith("T"));



    /**
     * CLAUDE.md "Engineering standards" §3: a generic suffix means the responsibility is not yet
     * understood. The classes listed predate the rule (D-045, W-045a); the list may only shrink.
     */
    @ArchTest
    static final ArchRule classes_have_no_generic_suffix =
            noClasses()
                    .that().areNotAnonymousClasses()
                    .and(DescribedPredicate.not(GRANDFATHERED_GENERIC_NAMES))
                    .and(DescribedPredicate.not(SHARED_T_PREFIXED_UTILITIES))
                    .should().haveSimpleNameEndingWith("Helper")
                    .orShould().haveSimpleNameEndingWith("Util")
                    .orShould().haveSimpleNameEndingWith("Utils")
                    .orShould().haveSimpleNameEndingWith("Manager")
                    .orShould().haveSimpleNameEndingWith("Impl")
                    .orShould().haveSimpleNameEndingWith("Data")
                    .orShould().haveSimpleNameEndingWith("Info")
                    .orShould().haveSimpleNameEndingWith("Processor")
                    .orShould().haveSimpleNameEndingWith("Common")
                    .orShould().haveSimpleNameEndingWith("Misc")
                    .because("CLAUDE.md §3: a class name states the domain concept, not a generic role");

    @ArchTest
    static final ArchRule no_field_injection =
            noFields()
                    .should()
                    .beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
                    .because("CLAUDE.md: DI is constructor-based via @RequiredArgsConstructor; injected fields are private final");

    @ArchTest
    static final ArchRule controllers_do_not_touch_repositories =
            noClasses()
                    .that().resideInAPackage("..controller..")
                    .should().dependOnClassesThat().resideInAPackage("..repository..")
                    .because("CLAUDE.md: controllers carry no business logic; they delegate to services");

    /**
     * PDFBox is handed untrusted bytes only in a child process ({@code DR 14} O6; W-131f for an upload, W-398f for a Gazette copy):
     * the two children and {@code PrintedText}, which only {@code PdfReadChild} calls, may read a PDF; nothing in the
     * application's own process may.
     */
    @ArchTest
    static final ArchRule only_children_read_pdfs =
            noClasses()
                    .that().haveNameNotMatching(".*\\.(PdfReadChild|PrintedText|GazetteReadChild)(\\$.*)?")
                    .should().dependOnClassesThat().haveFullyQualifiedName("org.apache.pdfbox.Loader")
                    .orShould().dependOnClassesThat().resideInAPackage("org.apache.pdfbox.text..")
                    .because("DR 14 O6: a hostile PDF may reach only a child process under limits, never the application");

    /**
     * The classes that may read {@link TransactionRepository}, each with why (W-540q11). It holds trades alone, so a class that asks
     * it how shares came misses every allotment, gift, opening and transfer; such a class reads {@code HoldingLedger} instead.
     */
    private static final Map<String, String> READERS_OF_TRADES_ALONE = Map.ofEntries(
            Map.entry("HoldingLedger", "joins the trades with the movements and transfers for everyone else"),
            Map.entry("HoldingRebuildDryRun", "reads all three tables to replay a holding"),
            Map.entry("LateTradeRebuild", "asks for the last trade dates of a broker"),
            Map.entry("SecurityMovementService", "reads all three tables to refuse an opening after an earlier entry"),
            Map.entry("HeldInstrumentsLookup", "collects codes from the lots, the trades and the movements"),
            Map.entry("CorporateActionUse", "asks whether any trade carries a corporate action's copy"),
            Map.entry("TradeOutcomeRecorder", "looks up one lot's buy, then its movement"),
            Map.entry("CapitalGainsSummaryService", "looks up one lot's movement, then its buy"),
            Map.entry("HoldingsReconciliationService", "sets a broker's last trade dates beside its statement"),
            Map.entry("PortfolioService", "records trades"),
            Map.entry("TransactionService", "records trades and lists them as trades"),
            Map.entry("BrokerCreditImport", "finds an IPO entered by hand as a trade, so its credit is not recorded twice"),
            Map.entry("HeldTradeService", "matches a held trade against the trades already recorded"),
            Map.entry("TradeAmendmentService", "corrects a trade"),
            Map.entry("RecordedDaySetOff", "corrects a day's trades"),
            Map.entry("ChargesByCodeEntry", "reads the one sale whose charges are entered"),
            Map.entry("DeliveryTradeCorrection", "corrects a trade"),
            Map.entry("IntradayTradesService", "reads squared-off trades, which never reach a holding"),
            Map.entry("ChargeReconciliationService", "sets a trade's charges beside the broker's"),
            Map.entry("BrokerHolderResetService", "deletes every table's rows of a broker and holder"),
            Map.entry("AccountHolderRows", "moves every table's rows to another holder"),
            Map.entry("StockRenameService", "renames a stock in every table"));

    /** Exact both ways: a new reader fails until it is listed with its reason, and a listed one that stopped reading comes off. */
    @ArchTest
    static void only_listed_classes_read_trades_alone(JavaClasses classes) {
        assertThat(readersOf(TransactionRepository.class, classes)).as("read HoldingLedger for how shares came; list a class here only if it means trades alone")
                .isEqualTo(READERS_OF_TRADES_ALONE.keySet());
    }

    private static Set<String> readersOf(Class<?> repository, JavaClasses classes) {
        return classes.stream()
                .filter(javaClass -> !javaClass.isAssignableTo(repository))
                .filter(javaClass -> javaClass.getDirectDependenciesFromSelf().stream()
                        .anyMatch(dependency -> dependency.getTargetClass().isEquivalentTo(repository)))
                .map(javaClass -> javaClass.getName().replaceAll("^.*\\.|\\$.*$", ""))
                .collect(Collectors.toSet());
    }

    /**
     * What a stock is, and what names it, is answered by {@code InstrumentService} and {@code InstrumentAliasService} (W-650, D-1631): a class
     * reading the rows itself would match a broker's or an exchange's code its own way, as six did.
     */
    private static final Map<Class<?>, Set<String>> READERS_OF_INSTRUMENTS = Map.of(
            InstrumentRepository.class, Set.of("InstrumentService", "InstrumentConfirmationService", "InstrumentProposalService"),
            InstrumentAliasRepository.class, Set.of("InstrumentAliasService", "InstrumentService", "InstrumentConfirmationService",
                    "InstrumentProposalService", "StockCodeFoldService"));

    @ArchTest
    static void only_the_instrument_services_read_the_instruments(JavaClasses classes) {
        READERS_OF_INSTRUMENTS.forEach((repository, readers) -> assertThat(readersOf(repository, classes))
                .as("ask InstrumentService or InstrumentAliasService, not " + repository.getSimpleName()).isEqualTo(readers));
    }

    @ArchTest
    static final ArchRule repositories_are_interfaces =
            classes()
                    .that().resideInAPackage("..repository..")
                    .and().haveSimpleNameEndingWith("Repository")
                    .should().beInterfaces()
                    .because("repositories are Spring Data derived-query interfaces, never hand-written classes");

    @ArchTest
    static final ArchRule controllers_are_named_and_annotated_consistently =
            classes()
                    .that().areAnnotatedWith("org.springframework.web.bind.annotation.RestController")
                    .should().haveSimpleNameEndingWith("Controller")
                    .andShould().resideInAPackage("..controller..")
                    .because("REST entry points are discoverable by name and location");

    /** A landlord's or lender's data is about someone who is not the user, so nothing the user shares may carry it (W-135, D-447 C5a). */
    @ArchTest
    static final ArchRule exports_carry_no_third_party_data =
            noClasses()
                    .that().resideInAPackage("..taxplanning.compute..").and().haveSimpleNameStartingWith("ComputationReport")
                    .should().dependOnClassesThat().haveNameMatching(".*\\.taxplanning\\.profile\\.(Landlord|Lender)\\w*")
                    .because("DR 14 O1.1 and DR 15 F3 exclude third-party data from any export the user shares");

    @ArchTest
    static final ArchRule tax_controllers_return_no_stored_document =
            methods()
                    .that().areDeclaredInClassesThat().resideInAnyPackage("..taxplanning.profile.controller..",
                            "..taxplanning.workspace.controller..", "..taxplanning.compute.controller..")
                    .should(new ArchCondition<JavaMethod>("return no @Entity type") {
                        @Override
                        public void check(JavaMethod method, ConditionEvents events) {
                            method.getReturnType().getAllInvolvedRawTypes().stream()
                                    .filter(type -> type.isAnnotatedWith("jakarta.persistence.Entity"))
                                    .forEach(type -> events.add(SimpleConditionEvent.violated(method,
                                            method.getFullName() + " returns the stored " + type.getName())));
                        }
                    })
                    .because("storage shapes and identifiers stay off the wire (TS T10, W-095, D-444)");

    @ArchTest
    static final ArchRule services_do_not_live_in_other_layers =
            noClasses()
                    .that().areAnnotatedWith("org.springframework.stereotype.Service")
                    .should().resideInAnyPackage("..controller..", "..repository..", "..entity..", "..dto..")
                    .because("CLAUDE.md layering: business logic never lives in the controller, "
                            + "repository or model layers. Modules may name their business packages "
                            + "freely (taxplanning uses engine/, recommendation/, document/) — what "
                            + "matters is that a @Service is not hiding inside another layer");

    @ArchTest
    static final ArchRule entities_are_not_exposed_from_repositories_upward =
            noClasses()
                    .that().resideInAPackage("..repository..")
                    .should().dependOnClassesThat().resideInAPackage("..controller..")
                    .because("dependencies point downward through the layers");

    /**
     * A time or a date is taken from the application's clock (W-402, D-959 C5a): a bare {@code now()} on {@code LocalDateTime},
     * {@code LocalDate}, {@code LocalTime}, {@code Instant}, {@code ZonedDateTime} or {@code OffsetDateTime} reads the machine's
     * clock, which a test cannot fix (W-382d widened the rule past the first two). A stored time takes
     * the clock {@code withZone(ZoneOffset.UTC)}; "today" is {@code LocalDate.now(clock)}, the business zone's date.
     */
    @ArchTest
    static final ArchRule no_time_without_the_clock =
            noClasses()
                    .should().callMethod(LocalDateTime.class, "now")
                    .orShould().callMethod(LocalDate.class, "now")
                    .orShould().callMethod(LocalTime.class, "now")
                    .orShould().callMethod(Instant.class, "now")
                    .orShould().callMethod(ZonedDateTime.class, "now")
                    .orShould().callMethod(OffsetDateTime.class, "now")
                    .because("D-958: stored times are UTC and \"today\" is the business zone's, both from the Clock bean");

    @ArchTest
    static final ArchRule no_console_printing =
            noClasses()
                    .should().accessField(System.class, "out")
                    .orShould().accessField(System.class, "err")
                    .because("CLAUDE.md: logging goes through Log4j2 (@Log4j2), never the console")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule columns_are_snake_case =
            fields()
                    .that().areAnnotatedWith("jakarta.persistence.Column")
                    .should(SnakeCaseNames.columnName())
                    .because("CLAUDE.md: tables and columns are snake_case");

    @ArchTest
    static final ArchRule tables_live_in_their_modules_schema =
            classes()
                    .that().areAnnotatedWith("jakarta.persistence.Table")
                    .should(ModuleSchemas.tableSchema())
                    .because("W-399 (D-1190): one schema per module, named after it");

    @ArchTest
    static final ArchRule collection_tables_live_in_their_modules_schema =
            fields()
                    .that().areAnnotatedWith("jakarta.persistence.CollectionTable")
                    .should(ModuleSchemas.collectionTableSchema())
                    .because("W-399 (D-1190): one schema per module, named after it");

    @ArchTest
    static final ArchRule tables_are_snake_case =
            classes()
                    .that().areAnnotatedWith("jakarta.persistence.Table")
                    .should(SnakeCaseNames.tableName())
                    .because("CLAUDE.md: tables and columns are snake_case");

    /**
     * Money rounding lives in one place (TL-8).
     *
     * <p>This does <b>not</b> enforce that every money write is canonicalised — ArchUnit reads
     * structure, not arithmetic, so no rule can see a missing {@code TMoney.add}. Behavioural tests
     * cover that. What it does catch is the failure that actually happened: the same HALF_UP paise
     * rounding was independently reimplemented three times, in {@code ChargeSummaryReport},
     * {@code ChargeReconciliationService} and again in {@code TMoney}. Three copies of a rounding
     * rule is how two of them eventually disagree.
     *
     * <p>{@code ChargeRounding} is exempt and is not a duplicate: it is the engine's configurable
     * per-rule policy, which also does CEILING and rupee scale, and is a different thing from
     * canonicalising a stored amount.
     */
    @ArchTest
    static final ArchRule money_rounding_lives_in_one_place =
            noClasses()
                    .that().resideOutsideOfPackage("..shared.util.money..")
                    .and().resideOutsideOfPackage("..taxengine.rules.money..")
                    .and().haveSimpleNameNotEndingWith("ChargeRounding")
                    .should().callMethod(BigDecimal.class, "setScale", int.class, RoundingMode.class)
                    .because("TL-8: paise rounding belongs to TMoney; a second copy is how two roundings diverge."
                            + " taxengine.rules.money is the second permitted home, not a third copy: TL-8 section 7 names"
                            + " 'anything filed on someone else's behalf' as the trigger for exact decimal storage,"
                            + " and taxplanning ships ITR-ready figures. Its rounding likewise lives in one package.");

    /**
     * The two money representations may never meet outside one named seam.
     *
     * <p>{@code TMoney} is canonicalised {@code double} (TL-8 Option B); {@code taxengine} is exact
     * decimal (TL-8 section 7). Both are correct for their own module and mixing them silently
     * discards the guarantee of whichever one loses. Conversion happens in {@code MoneyBridge},
     * inbound only, and nowhere else.
     *
     * <p>Vacuous until the engine has types — which is the point: the guard is in place before the
     * first {@code Money} is written, not after.
     */
    @ArchTest
    static final ArchRule taxengine_does_not_use_TMoney =
            noClasses()
                    .that().resideInAPackage("..taxengine..")
                    .should().accessClassesThat().haveFullyQualifiedName("com.thiru.wealthlens.shared.util.money.TMoney")
                    .because("taxengine is exact-decimal; TMoney is canonicalised double."
                            + " Conversion belongs to MoneyBridge in taxplanning.portfolio, and to nothing else");

    /**
     * Only the portfolio adapter converts a canonicalised {@code double} into an exact {@code Money}.
     *
     * <p>Matched by method name rather than by {@code MoneyBridge.class}: the class does not exist
     * yet, and a rule that cannot be written until the thing it guards exists is a rule that arrives
     * after the mistake. Expressed as {@code noClasses} so the input set is every class outside the
     * adapter package — ArchUnit 1.3 fails a rule whose {@code that()} matches nothing, and no class
     * calls this method today.
     */
    @ArchTest
    static final ArchRule only_the_adapter_converts =
            noClasses()
                    .that().resideOutsideOfPackage("..taxplanning.portfolio..")
                    .should().callMethodWhere(target(name("fromTMoney")))
                    .because("one seam, named and testable, rather than a conversion scattered per call site");

    /**
     * The engine fetches nothing.
     *
     * <p>Everything a computation may read arrives in {@code EngineInputs}. This is not tidiness:
     * the optimiser runs thousands of evaluations inside one request, and a single repository call
     * inside a node turns those into thousands of database round trips. It is also what makes a
     * computation reproducible years later — a result that re-read the database would not be.
     */
    @ArchTest
    static final ArchRule taxengine_fetches_nothing =
            noClasses()
                    .that().resideInAPackage("..taxengine..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..repository..", "org.springframework.data..", "..taxplanning..")
                    .because("everything the engine may read arrives in EngineInputs; it fetches nothing");

    /**
     * The engine reads no clock.
     *
     * <p>The instant of evaluation is an input, not ambient state. A clock inside makes a golden
     * test time-dependent and an audit irreproducible — and the design has rules keyed on filing
     * date and on an asset's acquisition date, which must be supplied, never inferred from today.
     */
    @ArchTest
    static final ArchRule taxengine_has_no_clock =
            noClasses()
                    .that().resideInAPackage("..taxengine..")
                    .should().callMethodWhere(target(name("now")))
                    .orShould().dependOnClassesThat().haveFullyQualifiedName("java.time.Clock")
                    .because("asOf is an EngineInputs field; a clock inside the engine makes golden tests"
                            + " time-dependent and audits irreproducible");

    /**
     * A node asks the context whether a rule applies in the regime, never the rule's row.
     *
     * <p>A row's {@code regimes} is half the answer: the regime's disallowance sets are the other half (D-165). A
     * node reading {@code appliesIn} itself applies a rule S2 s.202(2)(a) forbids — a wrong figure, explained as
     * allowed.
     */
    @ArchTest
    static final ArchRule nodes_ask_the_context_whether_a_rule_applies_in_the_regime =
            noClasses()
                    .that().resideInAPackage("..taxengine.node..")
                    .should().callMethod(RegimeApplicability.class, "appliesIn", RegimeCode.class)
                    .because("NodeContext.inRegime also applies the regime's disallowance sets (D-165)");

    /**
     * A node or an election names a rule set, never a row: the set's data chooses the row, by regime, person or item
     * (D-252, D-253); an election reads it through its node (D-255).
     *
     * <p>A row named in Java is one a new regime's or a new item's row cannot replace without a code edit, which is
     * what W-088m1, W-088m2 and W-088m4 removed. Both ways to name one are closed: the generated {@code RuleIds}, and a
     * {@code RuleId} built from its text (D-254).
     */
    @ArchTest
    static final ArchRule nodes_and_elections_reach_rules_through_rule_sets =
            noClasses()
                    .that().resideInAnyPackage("..taxengine.node..", "..taxengine.election..")
                    .should().dependOnClassesThat().belongToAnyOf(RuleIds.class)
                    .orShould().callConstructor(RuleId.class, String.class)
                    .because("a node or election names a RuleSetId and the pack's data chooses the row (D-252 – D-255)");

    /**
     * Money is {@code Money}, and rates are {@code Rate}.
     *
     * <p>Expressed as a dependency rule rather than a field rule because {@code taxengine} has no
     * fields yet, and ArchUnit 1.3 fails a rule that checks nothing. It is also stronger: it catches
     * a {@code BigDecimal} parameter, return type or local, not only a field.
     */
    @ArchTest
    static final ArchRule tax_modules_use_money_not_bigdecimal =
            noClasses()
                    .that().resideInAPackage("..taxengine..")
                    .and().resideOutsideOfPackage("..taxengine.rules.money..")
                    .should().dependOnClassesThat().haveFullyQualifiedName("java.math.BigDecimal")
                    .because("D-MONEY: money is Money, rates are Rate, and nothing else is either."
                            + " Money lives in taxengine.rules.money because a rule pack holds rupee figures --"
                            + " slab band bounds, the 80C ceiling, the standard deduction -- so the rules"
                            + " vocabulary needs it by its nature (B-001, W-013; package since D-048).");

    /**
     * The rules vocabulary never reaches into the engine that runs it.
     *
     * <p>Until decision D-048 {@code taxrules} was a module of its own and Spring Modulith enforced this
     * direction. Folding it into {@code taxengine} kept every other reason for the split and lost only
     * that check, so it is restated here: a cap shape or a pack type that imported a node, the pipeline
     * or a result would make the law depend on how it happens to be evaluated.
     */
    @ArchTest
    static final ArchRule rules_do_not_depend_on_the_runner =
            noClasses()
                    .that().resideInAPackage("..taxengine.rules..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..taxengine.input..", "..taxengine.pipeline..",
                            "..taxengine.trace..", "..taxengine.result..")
                    .because("D-048: the law is data plus the arithmetic of single rules; ordering, carrying"
                            + " values and tracing belong to the runner, which may read the rules and never"
                            + " the reverse.");

    /**
     * The charge calculation stands apart from the rest of the portfolio (W-677, D-1652): it reads the kinds of a trade, an
     * instrument and a corporate action, looks an instrument up, and never reaches a stored trade, a holding or a profit.
     */
    @ArchTest
    static final ArchRule charge_engine_reads_only_kinds_and_instruments =
            noClasses()
                    .that().resideInAPackage("..portfolio.charges.engine..")
                    .should().dependOnClassesThat(resideInAPackage("..wealthlens.portfolio..")
                            .and(not(resideInAnyPackage("..portfolio.charges..", "..portfolio.dto.enums..",
                                    "..portfolio.event.dto.enums..")))
                            .and(not(simpleNameStartingWith("Instrument"))).and(not(simpleName("FundShares"))))
                    .because("D-1652: a rate card is worked out from the trade handed in; if charges ever leave the"
                            + " portfolio, this is the part that goes as it stands");

    /**
     * Names withdrawn in favour of another abstraction: {@code ComputationStep} for the DAG's
     * {@code ComputationNode}; {@code VerificationStatus} and {@code DraftOrFinal} for the three
     * status axes (D-036, {@code W-045e}).
     *
     * <p>Not an ArchUnit rule: ArchUnit reads bytecode, and this is a name that must not appear in
     * source at all. It is a gate because the withdrawal was already missed once — the name survived
     * in ten design documents after being replaced, which is the same two-vocabularies failure this
     * whole design was written to avoid.
     */
    @Test
    void withdrawn_abstraction_names_do_not_appear_in_source() throws IOException {
        Map<String, String> withdrawn = Map.of(
                "ComputationStep", "ComputationNode (23-architecture-consolidation.md A4)",
                "VerificationStatus", "VerificationLevel (D-036)",
                "DraftOrFinal", "LegalStatus on the rule version (D-036)");
        Path root = Path.of("src");
        try (Stream<Path> paths = Files.walk(root)) {
            List<String> offenders = paths
                    .filter(Files::isRegularFile)
                    .filter(f -> f.toString().endsWith(".java"))
                    // This file is exempt: it names the withdrawn abstraction in order to forbid it,
                    // the same shape as ChargeRounding's exemption from the money rule above. The
                    // first run of this gate caught exactly this file, which is how we know it bites.
                    .filter(f -> !f.endsWith("ArchitectureTest.java"))
                    .filter(f -> {
                        try {
                            String source = Files.readString(f);
                            return withdrawn.keySet().stream().anyMatch(source::contains);
                        } catch (IOException e) {
                            throw new IllegalStateException("could not read " + f, e);
                        }
                    })
                    .map(Path::toString)
                    .toList();
            if (!offenders.isEmpty()) {
                throw new AssertionError(
                        "Withdrawn names (name → replacement: " + withdrawn + ") still appear in: " + offenders);
            }
        }
    }

    /**
     * No node maps a category to a rule set — the pattern W-088m2 replaced with conditions on the item, so a new
     * category is a row, not a map entry (review E1; D-254).
     *
     * <p>A source scan, because ArchUnit reads erased bytecode and cannot see a map's value type; the shape is the
     * withdrawn-name gate above.
     */
    @Test
    void nodes_hold_no_map_to_a_rule_set() throws IOException {
        Pattern mapToRuleSet = Pattern.compile("Map<[^;=()]*,\\s*([\\w.]+\\.)?RuleSetId>");
        Path root = Path.of("src/main/java/com/thiru/wealthlens/taxengine/node");
        try (Stream<Path> paths = Files.walk(root)) {
            List<String> offenders = paths
                    .filter(Files::isRegularFile)
                    .filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> {
                        try {
                            return mapToRuleSet.matcher(Files.readString(f)).find();
                        } catch (IOException e) {
                            throw new IllegalStateException("could not read " + f, e);
                        }
                    })
                    .map(Path::toString)
                    .sorted()
                    .toList();
            assertThat(offenders)
                    .as("A node chooses a row by the item's facts in the set's rows (ItemFactIs), never by a map to a"
                            + " rule set (D-253, D-254)")
                    .isEmpty();
        }
    }

    /**
     * CLAUDE.md "Engineering standards" §3: one word per concept. Two top-level classes sharing a
     * simple name in different modules make every import a guess (D-045, W-045a).
     */
    @Test
    void simple_class_names_are_unique() {
        Map<String, List<String>> byName = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.thiru.wealthlens")
                .stream()
                .filter(javaClass -> javaClass.isTopLevelClass())
                .filter(javaClass -> !javaClass.getSimpleName().equals("package-info"))
                .collect(Collectors.groupingBy(
                        JavaClass::getSimpleName,
                        TreeMap::new,
                        Collectors.mapping(JavaClass::getName, Collectors.toList())));

        Map<String, List<String>> duplicates = new TreeMap<>();
        byName.forEach((name, classes) -> {
            if (classes.size() > 1) {
                duplicates.put(name, classes);
            }
        });

        assertThat(duplicates)
                .as("top-level classes sharing a simple name — rename one to the concept it states")
                .isEmpty();
    }

    /**
     * CLAUDE.md §4: money is never compared with a bare {@code assertEquals}, which compares doubles bit for bit or within a
     * hand-picked delta (W-496, D-1317). Read by signature, so no getter's name is guessed at: every floating-point comparison
     * in a test goes through {@code MoneyAssert} for money, or AssertJ for a quantity, a rate or a ratio.
     */
    @Test
    void tests_doNotCompareDoublesWithJUnitAssertEquals() {
        Set<String> floating = Set.of("double", "float", "java.lang.Double", "java.lang.Float");
        List<String> calls = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
                .importPackages("com.thiru.wealthlens")
                .stream()
                .flatMap(javaClass -> javaClass.getMethodCallsFromSelf().stream())
                .filter(call -> call.getTargetOwner().getName().equals("org.junit.jupiter.api.Assertions")
                        && call.getName().equals("assertEquals")
                        && call.getTarget().getRawParameterTypes().stream().anyMatch(type -> floating.contains(type.getName())))
                .map(call -> call.getSourceCodeLocation().toString())
                .distinct()
                .sorted()
                .toList();

        assertThat(calls)
                .as("JUnit assertEquals on a floating-point value — MoneyAssert for money, AssertJ isCloseTo for the rest")
                .isEmpty();
    }
}
