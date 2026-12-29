package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardClash;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeInstrumentDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeSeedReport;
import com.thiru.wealthlens.portfolio.charges.dto.response.FieldDifference;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeInstrumentResolver;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Loads the shipped charge catalogue, rate cards and scheme profiles into the database.
 *
 * <h2>It runs when asked, not at startup</h2>
 * {@code POST /api/v1/admin/charges/seed} is the only caller. Seeding at {@code @PostConstruct} meant a
 * deployment wrote rate cards as a side effect of booting, in every environment, with no record of
 * who or when — there is no security context during startup, so not one document could name its
 * author. See ADR-27.
 *
 * <h2>It fails fast</h2>
 * A malformed or missing rate card is refused rather than skipped: an application left with whatever did load
 * goes on to price real trades from it, and the resulting charges look exactly like correct ones (AC-9).
 *
 * <h2>Order matters</h2>
 * The catalogue is written before the cards, because the validator rejects any rule code absent from
 * it. Seeding a card first would fail against an empty catalogue. Instrument profiles come last:
 * they are what the mutual fund cards declare {@code requiresInstrumentProfile} against, and they
 * name catalogue codes of their own.
 *
 * <h2>Idempotent by code</h2>
 * A catalogue entry already present is left alone, and so is a
 * schedule whose {@code scheduleCode} is on file — including one an operator has since edited, which
 * must not be silently overwritten by the shipped version. A corrected shipped card reaches a stored one only
 * through {@link #applyShipped}, asked for by name. A profile carries no code, so its
 * identity is the scheme and the date its version took effect.
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class ChargeSeederService {

    private static final String CATALOGUE = "classpath:data/charges/charge-catalogue.json";
    private static final String SCHEDULES = "classpath*:data/charges/*.json";
    private static final String INSTRUMENTS = "classpath*:data/charges/instruments/*.json";
    private static final String CATALOGUE_FILE = "charge-catalogue.json";

    /** Set on save (the entity's own id, JPA auditing), absent from every shipped file, and therefore never drift. */
    private static final List<String> DATABASE_OWNED = List.of("id", "auditMetadata");

    private final ChargeCatalogueRepository chargeCatalogueRepository;
    private final ChargeScheduleRepository chargeScheduleRepository;
    private final ChargeInstrumentRepository chargeInstrumentRepository;
    private final ChargeScheduleValidator chargeScheduleValidator;
    private final ChargeScheduleResolver chargeScheduleResolver;
    private final ChargeInstrumentResolver chargeInstrumentResolver;

    /**
     * Injected rather than constructed, so the failure path when the classpath cannot be listed is
     * reachable from a test.
     *
     * <p>Declared as the {@code ApplicationContext} rather than as the {@code ResourcePatternResolver}
     * it is used as. Both work — the context is one — and {@code ApplicationContext} is registered as a
     * resolvable dependency, so it is unambiguous by construction.
     */
    private final ApplicationContext resourceResolver;

    /**
     * An omitted boolean means false, which is what the entity defaults to and what a rate card
     * means by leaving {@code perLot} or {@code appliesToCorporateActions} out. Jackson 3 turned
     * {@code FAIL_ON_NULL_FOR_PRIMITIVES} on by default, so without this a card is rejected for not
     * restating every flag it does not use.
     *
     * <p>An unknown property is refused, the opposite of Jackson 3's default: a misspelt key would
     * otherwise vanish and the card would seed with the field unset and nothing to say so (W-203).
     */
    private final ObjectMapper objectMapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /**
     * Applies the shipped catalogue, rate cards and scheme profiles, and says what it did.
     *
     * <p>Called by {@code POST /api/v1/admin/charges/seed} and by nothing else, so every seeded row names who
     * wrote it (ADR-27).
     *
     * <p>Safe to run repeatedly: everything here is idempotent, and a second run reports that it
     * wrote nothing rather than doing anything twice.
     *
     * @param auditor recorded on the report. The rows themselves are stamped by Spring Data's
     *                auditing, which reads the authenticated caller through {@code SecurityAuditorAware}
     */
    @Transactional
    public ChargeSeedReport seed(String auditor) {
        log.info("Seeding charge catalogue, rate cards and scheme profiles, requested by {}", auditor);
        List<String> catalogue = seedCatalogue();
        List<String> schedulesCreated = new ArrayList<>();
        List<String> schedulesSkipped = new ArrayList<>();
        seedSchedules(schedulesCreated, schedulesSkipped);

        List<String> instrumentsCreated = new ArrayList<>();
        List<String> instrumentsSkipped = new ArrayList<>();
        seedInstruments(instrumentsCreated, instrumentsSkipped);

        // Anything already resolved for a scope must not outlive the cards this run wrote. Both
        // resolvers cache misses as well as hits, so neither would re-ask on its own.
        chargeScheduleResolver.evictAll();
        chargeInstrumentResolver.evictAll();

        ChargeSeedReport report = new ChargeSeedReport(auditor, catalogue, schedulesCreated,
                schedulesSkipped, instrumentsCreated, instrumentsSkipped, findDrift(), findInstrumentDrift());
        log.info("Charge seeding completed: {} codes, {} cards, {} profiles written; {} drifted",
                catalogue.size(), schedulesCreated.size(), instrumentsCreated.size(), report.drift().size());
        return report;
    }

    private List<String> seedCatalogue() {
        List<String> created = new ArrayList<>();
        for (ChargeCatalogueEntity entry : readAll(resource(CATALOGUE), ChargeCatalogueEntity::new)) {
            // The gate every code enters through. A code is a stored map key downstream (ChargeCodes), so
            // one without the stored shape has to be refused here rather than at save time.
            ChargeCodes.validate(entry.getCode());
            // A catalogue entry that has priced something must not be silently rewritten.
            if (chargeCatalogueRepository.findByCode(entry.getCode()).isPresent()) {
                continue;
            }
            chargeCatalogueRepository.save(entry);
            created.add(entry.getCode());
            log.info("Seeded charge code {}", entry.getCode());
        }
        return created;
    }

    private void seedSchedules(List<String> created, List<String> skipped) {
        // Checked across the shipped set, not per file: an overlap is a relationship between two
        // cards, so no amount of validating one of them can see it.
        ChargeScheduleWindows.requireNoOverlap(scheduleFiles().stream()
                .map(file -> read(file, ChargeScheduleEntity::new))
                .toList());

        for (Resource file : scheduleFiles()) {
            ChargeScheduleEntity schedule = read(file, ChargeScheduleEntity::new);

            ChargeScheduleEntity onFile =
                    chargeScheduleRepository.findByScheduleCode(schedule.getScheduleCode()).orElse(null);
            if (onFile != null) {
                // Possibly edited since; the shipped version must not overwrite it. Said out loud,
                // because skipping quietly is how a database and the repository beside it come to
                // disagree about what every user is charged with nothing reporting the difference.
                List<FieldDifference> differences = difference(onFile, schedule);
                if (!differences.isEmpty()) {
                    log.warn("Charge schedule {} on file differs from the shipped file {} in {}; "
                                    + "leaving the stored card alone. GET /api/v1/admin/charges/charge-schedules/drift lists this.",
                            schedule.getScheduleCode(), file.getFilename(), fieldsOf(differences));
                }
                skipped.add(schedule.getScheduleCode());
                continue;
            }

            // Validated before persisting, so a typo stops the build rather than a quarter of trades.
            // Rewrapped: BadRequestException maps to HTTP 400, and a rate card this application
            // ships is not a bad request from anyone — it is bad data of our own, and the message
            // has to name the file whoever fixes it will open.
            try {
                chargeScheduleValidator.validate(schedule);
            } catch (BadRequestException e) {
                throw new IllegalStateException("Shipped charge rate card " + file.getFilename()
                        + " is invalid: " + e.getMessage(), e);
            }
            chargeScheduleRepository.save(schedule);
            created.add(schedule.getScheduleCode());
            log.info("Seeded charge schedule {} for {}", schedule.getScheduleCode(), schedule.getBrokerName());
        }
    }

    /**
     * Every shipped card that does not match the one on file, and every one not on file at all.
     *
     * <p>Read live rather than remembered from startup: a card published through the API after the
     * application came up is exactly the kind of divergence worth seeing, and a report that only
     * describes boot time would miss it.
     */
    public List<ChargeScheduleDrift> findDrift() {
        List<ChargeScheduleDrift> drift = new ArrayList<>();
        Map<String, ChargeScheduleEntity> cards = chargeScheduleRepository.findAll().stream()
                .collect(Collectors.toMap(ChargeScheduleEntity::getScheduleCode, Function.identity()));

        for (Resource file : scheduleFiles()) {
            ChargeScheduleEntity shipped = read(file, ChargeScheduleEntity::new);
            ChargeScheduleEntity onFile = cards.get(shipped.getScheduleCode());

            if (onFile == null) {
                drift.add(ChargeScheduleDrift.absent(shipped.getScheduleCode(), file.getFilename()));
                continue;
            }
            List<FieldDifference> differences = difference(onFile, shipped);
            if (!differences.isEmpty()) {
                drift.add(ChargeScheduleDrift.of(shipped.getScheduleCode(), file.getFilename(), differences));
            }
        }
        return drift;
    }

    /**
     * Brings a stored card in line with its shipped file — the one way a corrected card reaches a database that
     * already holds it, since {@link #seed} never overwrites one (W-221, D-1180). The file stays the source of a
     * card; trades already priced keep their charges (ADR-32).
     *
     * @return the fields it changed, none when the stored card already matches, so a second run changes nothing
     * @throws BadRequestException if no shipped file or no stored card has the code, or applying it would make
     *                             stored cards overlap where they did not
     */
    @Transactional
    public ChargeScheduleDrift applyShipped(String scheduleCode) {
        Resource file = scheduleFiles().stream()
                .filter(candidate -> read(candidate, ChargeScheduleEntity::new).getScheduleCode().equals(scheduleCode))
                .findFirst()
                .orElseThrow(() -> RateCardRefusal.of(Reason.NOT_SHIPPED, scheduleCode, "No shipped rate card has the code " + scheduleCode));
        ChargeScheduleEntity shipped = read(file, ChargeScheduleEntity::new);
        ChargeScheduleEntity stored = chargeScheduleRepository.findByScheduleCode(scheduleCode)
                .orElseThrow(() -> RateCardRefusal.of(Reason.NOT_ON_FILE, scheduleCode, "Rate card " + scheduleCode
                        + " is not on file; POST /api/v1/admin/charges/seed writes it"));

        List<FieldDifference> changed = difference(stored, shipped);
        if (changed.isEmpty()) {
            return ChargeScheduleDrift.of(scheduleCode, file.getFilename(), changed);
        }
        try {
            chargeScheduleValidator.validate(shipped);
        } catch (BadRequestException e) {
            throw new IllegalStateException("Shipped charge rate card " + file.getFilename()
                    + " is invalid: " + e.getMessage(), e);
        }
        requireNoNewOverlap(stored, shipped);

        // Read into the stored card, so its id and audit trail stay; a field the file leaves out would keep the
        // stored value, which is refused rather than saved half-applied
        read(file, () -> stored);
        List<FieldDifference> unapplied = difference(stored, shipped);
        if (!unapplied.isEmpty()) {
            throw new IllegalStateException("Shipped charge rate card " + file.getFilename() + " leaves out "
                    + fieldsOf(unapplied) + ", so applying it would keep the stored values; state them in the file");
        }
        chargeScheduleRepository.save(stored);
        chargeScheduleResolver.evictAll();
        log.info("Applied shipped charge schedule {} from {}: {} changed", scheduleCode, file.getFilename(), fieldsOf(changed));
        return ChargeScheduleDrift.of(scheduleCode, file.getFilename(), changed);
    }

    /**
     * Refuses a change that would make the stored cards overlap where they did not. An overlap already stored is
     * left to its own correction: refusing every change while one stands would block the fix to it too.
     */
    private void requireNoNewOverlap(ChargeScheduleEntity stored, ChargeScheduleEntity shipped) {
        List<ChargeScheduleEntity> others = chargeScheduleRepository.findAll().stream()
                .filter(card -> !card.getScheduleCode().equals(stored.getScheduleCode()))
                .toList();
        List<RateCardClash> before = ChargeScheduleWindows.clashes(Stream.concat(others.stream(), Stream.of(stored)).toList());
        List<RateCardClash> introduced = new ArrayList<>(
                ChargeScheduleWindows.clashes(Stream.concat(others.stream(), Stream.of(shipped)).toList()));
        introduced.removeAll(before);
        if (!introduced.isEmpty()) {
            throw RateCardRefusal.ofClashes(Reason.DAYS_OVERLAP, Optional.of(stored.getScheduleCode()), introduced, "Applying rate card " + stored.getScheduleCode()
                    + " would make cards of one scope overlap, so a trade in the overlap would be priced by whichever"
                    + " the resolver happened to prefer: " + ChargeScheduleWindows.named(introduced));
        }
    }

    /**
     * The top-level fields on which a stored card and its shipped file disagree.
     *
     * <p>Compared as trees rather than field by field, so a rule added, removed or repriced inside
     * the embedded list is caught without this method having to know what a rule is. The database
     * owns {@code id} and {@code auditMetadata} and no file has them, so they are dropped first —
     * otherwise every card drifts and the report is noise nobody reads.
     */
    private List<FieldDifference> difference(Object onFile, Object shipped) {
        JsonNode stored = comparable(onFile);
        JsonNode file = comparable(shipped);

        // One side's property names are enough: both are the same class serialised the same way, so
        // the sets are identical.
        List<FieldDifference> differing = new ArrayList<>();
        for (String field : sorted(file.propertyNames())) {
            if (!Objects.equals(stored.get(field), file.get(field))) {
                differing.add(new FieldDifference(field, stored.get(field), file.get(field)));
            }
        }
        return differing;
    }

    private static List<String> fieldsOf(List<FieldDifference> differences) {
        return differences.stream().map(FieldDifference::field).toList();
    }

    /** Ordered, so a report reads the same twice and a test can assert it without sorting first. */
    private static Set<String> sorted(Iterable<String> names) {
        Set<String> ordered = new TreeSet<>();
        names.forEach(ordered::add);
        return ordered;
    }

    private JsonNode comparable(Object entity) {
        ObjectNode node = (ObjectNode) objectMapper.valueToTree(entity);
        DATABASE_OWNED.forEach(node::remove);
        return node;
    }

    /**
     * The scheme profiles the mutual fund cards depend on.
     *
     * <p>A profile is not a rate card and must not be read as one, which is why they live in their
     * own directory: the schedule pattern does not descend into it, so adding a profile cannot
     * accidentally be parsed as a schedule with every field null.
     */
    private void seedInstruments(List<String> created, List<String> skipped) {
        for (Resource file : instrumentFiles()) {
            ChargeInstrumentEntity instrument = read(file, ChargeInstrumentEntity::new);

            if (chargeInstrumentRepository
                    .findByStockCodeAndStartDate(instrument.getStockCode(), instrument.getStartDate())
                    .isPresent()) {
                // Possibly edited since; the shipped version must not overwrite it.
                skipped.add(instrument.getStockCode());
                continue;
            }

            try {
                chargeScheduleValidator.validate(instrument);
            } catch (BadRequestException e) {
                throw new IllegalStateException("Shipped charge instrument profile " + file.getFilename()
                        + " is invalid: " + e.getMessage(), e);
            }
            chargeInstrumentRepository.save(instrument);
            created.add(instrument.getStockCode());
            log.info("Seeded charge instrument profile for {}", instrument.getStockCode());
        }
    }

    /** Sorted, so seeding order is the same on every machine and a failure reproduces. */
    private List<Resource> scheduleFiles() {
        return seedFiles(SCHEDULES, "charge rate cards").stream()
                .filter(resource -> !CATALOGUE_FILE.equals(resource.getFilename()))
                .toList();
    }

    /** The shipped scheme profiles, sorted as the cards are. */
    private List<Resource> instrumentFiles() {
        return seedFiles(INSTRUMENTS, "charge instrument profiles");
    }

    /**
     * Every shipped scheme profile that does not match the one on file, and every one not on file at all (W-221a).
     *
     * <p>Read live rather than remembered from startup: a profile corrected through the API after the application came
     * up is exactly the kind of divergence worth seeing, and a report that only described boot time would miss it.
     */
    public List<ChargeInstrumentDrift> findInstrumentDrift() {
        List<ChargeInstrumentDrift> drift = new ArrayList<>();
        Map<ProfileVersion, ChargeInstrumentEntity> profiles = chargeInstrumentRepository.findAll().stream()
                .collect(Collectors.toMap(ProfileVersion::of, Function.identity()));
        for (Resource file : instrumentFiles()) {
            ChargeInstrumentEntity shipped = read(file, ChargeInstrumentEntity::new);
            ChargeInstrumentEntity onFile = profiles.get(ProfileVersion.of(shipped));

            if (onFile == null) {
                drift.add(ChargeInstrumentDrift.absent(shipped.getStockCode(), shipped.getStartDate(), file.getFilename()));
                continue;
            }
            List<FieldDifference> differences = difference(onFile, shipped);
            if (!differences.isEmpty()) {
                drift.add(ChargeInstrumentDrift.of(shipped.getStockCode(), shipped.getStartDate(), file.getFilename(),
                        differences));
            }
        }
        return drift;
    }

    /** What names one scheme profile: a scheme that changed its load has one for each start date. */
    private record ProfileVersion(String stockCode, LocalDate startDate) {

        private static ProfileVersion of(ChargeInstrumentEntity profile) {
            return new ProfileVersion(profile.getStockCode(), profile.getStartDate());
        }
    }

    /**
     * Brings a stored scheme profile in line with its shipped file — the one way a corrected profile reaches a database
     * that already holds it, since {@link #seed} never overwrites one (W-221a). The file stays the source of a profile;
     * trades already priced keep their charges (ADR-32).
     *
     * @return the fields it changed, none when the stored profile already matches, so a second run changes nothing
     * @throws BadRequestException if no shipped file or no stored profile matches the scheme and day
     */
    @Transactional
    public ChargeInstrumentDrift applyShippedInstrument(String stockCode, LocalDate startDate) {
        Resource file = instrumentFiles().stream()
                .filter(candidate -> {
                    ChargeInstrumentEntity shipped = read(candidate, ChargeInstrumentEntity::new);
                    return shipped.getStockCode().equals(stockCode) && startDate.equals(shipped.getStartDate());
                })
                .findFirst()
                .orElseThrow(() -> RateCardRefusal.of(Reason.NOT_SHIPPED, stockCode, "No shipped instrument profile has " + stockCode + " from "
                        + startDate));
        ChargeInstrumentEntity shipped = read(file, ChargeInstrumentEntity::new);
        ChargeInstrumentEntity stored = chargeInstrumentRepository.findByStockCodeAndStartDate(stockCode, startDate)
                .orElseThrow(() -> RateCardRefusal.of(Reason.NOT_ON_FILE, stockCode, "Instrument profile " + stockCode + " from " + startDate
                        + " is not on file; POST /api/v1/admin/charges/seed writes it"));

        List<FieldDifference> changed = difference(stored, shipped);
        if (changed.isEmpty()) {
            return ChargeInstrumentDrift.of(stockCode, startDate, file.getFilename(), changed);
        }
        try {
            chargeScheduleValidator.validate(shipped);
        } catch (BadRequestException e) {
            throw new IllegalStateException("Shipped charge instrument profile " + file.getFilename()
                    + " is invalid: " + e.getMessage(), e);
        }

        // Read into the stored profile, so its id and audit trail stay; a field the file leaves out would keep the
        // stored value, which is refused rather than saved half-applied
        read(file, () -> stored);
        List<FieldDifference> unapplied = difference(stored, shipped);
        if (!unapplied.isEmpty()) {
            throw new IllegalStateException("Shipped charge instrument profile " + file.getFilename() + " leaves out "
                    + fieldsOf(unapplied) + ", so applying it would keep the stored values; state them in the file");
        }
        chargeInstrumentRepository.save(stored);
        chargeInstrumentResolver.evictAll();
        log.info("Applied shipped charge instrument profile {} from {}: {} changed", stockCode, file.getFilename(), fieldsOf(changed));
        return ChargeInstrumentDrift.of(stockCode, startDate, file.getFilename(), changed);
    }

    private List<Resource> seedFiles(String pattern, String what) {
        try {
            return Arrays.stream(resourceResolver.getResources(pattern))
                    .sorted(Comparator.comparing(Resource::getFilename))
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not list the shipped " + what, e);
        }
    }


    private Resource resource(String location) {
        return resourceResolver.getResource(location);
    }

    /**
     * Reads a seed file into an instance this method constructs, rather than one Jackson does.
     *
     * <p>That is not a style preference. Jackson 3's constructor detector builds a Lombok class
     * through its visible all-args constructor by default, even when a public no-arg constructor
     * exists ({@code ConstructorDetector.DEFAULT} — the compiled entity carries no
     * {@code @ConstructorProperties}), and a card built through it has a <em>null</em>
     * {@code auditMetadata} where a card built through the no-arg constructor has an empty one.
     * Spring Data's auditing fills an object; it does not create one, so a card built that way would be saved with no
     * audit metadata, unlike every other entity this application writes.
     *
     * <p>Updating a pre-built instance keeps the initialiser and gives auditing something to write
     * into. Nothing here sets a single audit field: {@code SecurityAuditorAware} and
     * {@code @EnableJpaAuditing} ({@code JpaAuditingConfig}) do that, as they already did everywhere else.
     */
    <T> T read(Resource file, Supplier<T> factory) {
        try (InputStream stream = file.getInputStream()) {
            return objectMapper.readerForUpdating(factory.get()).readValue(stream);
        } catch (IOException | JacksonException e) {
            throw new IllegalStateException(
                    "Could not read the charge seed file " + file.getFilename() + ": " + e.getMessage(), e);
        }
    }

    /** The same, for a file holding an array of them. */
    private <T> List<T> readAll(Resource file, Supplier<T> factory) {
        List<T> values = new ArrayList<>();
        try (InputStream stream = file.getInputStream()) {
            for (JsonNode element : objectMapper.readTree(stream)) {
                values.add(objectMapper.readerForUpdating(factory.get()).readValue(element));
            }
            return values;
        } catch (IOException | JacksonException e) {
            throw new IllegalStateException(
                    "Could not read the charge seed file " + file.getFilename() + ": " + e.getMessage(), e);
        }
    }
}
