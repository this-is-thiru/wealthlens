package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The instrument registry's aliases (W-440b, D-1055, C14a C15a): which stock code each value a broker's file writes names, so an import
 * finds a trade's instrument by what the file says rather than by how it looks. Strict until the owner eases it: a value is kept
 * exactly as written, an ISIN has the shape every ISIN in the owner's Zerodha files has, and a value never names two codes. An ISIN
 * carries the days it was its code's, and a code holds at most one ISIN on any day (W-521, D-1298), so "the ISIN of this code on this
 * day" has one answer or none.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentAliasService {

    /** Two letters, nine letters or digits, a digit: all twelve ISINs of the owner's Zerodha equity and fund tradebooks. */
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    /** Where the owner states what an instrument is, what names it and when an ISIN was its own. */
    public static final String CONFIRMATION_ROUTE = "POST /api/v1/admin/portfolio/instruments/confirmations";

    private final InstrumentAliasRepository instrumentAliasRepository;
    private final InstrumentService instrumentService;
    private final ImportFileReads importFileReads;
    private final ApplicationEventPublisher applicationEventPublisher;

    /**
     * Writes each alias not yet on file and skips each already naming the same code. Any refusal refuses the whole list, so a
     * correction is never half applied.
     */
    public void register(List<InstrumentAliasRequest> aliases) {
        Map<AliasKey, String> inThisList = new HashMap<>();
        aliases.forEach(alias -> requireShape(alias, inThisList));

        List<InstrumentAliasEntity> toWrite = new ArrayList<>();
        for (InstrumentAliasRequest alias : aliases) {
            InstrumentAliasEntity onFile =
                    instrumentAliasRepository.findAlias(alias.kind(), alias.brokerName(), alias.value()).orElse(null);
            if (onFile == null) {
                toWrite.add(new InstrumentAliasEntity(null, alias.kind(), alias.brokerName(), alias.value(), alias.stockCode(),
                        alias.validFrom(), alias.validTo(), null));
            } else if (!onFile.getStockCode().equals(alias.stockCode())) {
                throw InstrumentEntryRefusal.ofIdentifiers(Reason.NAMES_ANOTHER_STOCK, List.of(alias.stockCode(), onFile.getStockCode()),
                        List.of(alias.value()), alias.kind() + " " + alias.value() + " already names " + onFile.getStockCode()
                        + ", so it cannot name " + alias.stockCode() + "; nothing was registered.");
            } else if (!IsinDays.of(onFile).equals(IsinDays.of(alias))) {
                throw InstrumentEntryRefusal.ofIdentifiers(Reason.DAYS_DIFFER, List.of(alias.stockCode()), List.of(alias.value()),
                        alias.describe() + " is on file " + IsinDays.of(onFile).describe() + ", not "
                        + IsinDays.of(alias).describe() + "; nothing was registered.");
            }
        }
        requireOneIsinPerDay(toWrite);
        instrumentService.requireOnFile(toWrite.stream().map(InstrumentAliasEntity::getStockCode).collect(Collectors.toSet()));
        instrumentAliasRepository.saveAll(toWrite);
        if (!toWrite.isEmpty()) {
            applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        }
        log.info("Instrument aliases: {} registered, {} already on file", toWrite.size(), aliases.size() - toWrite.size());
    }

    /**
     * The stock code a value names, as the file writes it; empty when the owner has not registered it.
     *
     * @param fileBroker whose file it is; looked up only for a name of the broker's own
     */
    @Transactional(readOnly = true)
    public Optional<String> stockCodeOf(InstrumentAliasKind kind, BrokerName fileBroker, String value) {
        return instrumentAliasRepository.findAlias(kind, kind.isBrokersOwn() ? fileBroker : null, value)
                .map(InstrumentAliasEntity::getStockCode);
    }

    /**
     * Each registered ISIN that was its code's on {@code day}, with that code (W-590, D-1513), in one read: a caller matching
     * a whole market's ISINs would otherwise ask the database once for each.
     */
    @Transactional(readOnly = true)
    public Map<String, String> stockCodesByIsinOn(LocalDate day) {
        return instrumentAliasRepository.findByKind(InstrumentAliasKind.ISIN).stream()
                .filter(alias -> IsinDays.of(alias).contains(day))
                .collect(Collectors.toMap(InstrumentAliasEntity::getValue, InstrumentAliasEntity::getStockCode));
    }

    /** The whole registry in one read, for a caller with a list to resolve (W-540q7). */
    @Transactional(readOnly = true)
    public RegisteredAliases registeredAliases() {
        return RegisteredAliases.of(instrumentAliasRepository.findAll());
    }

    /**
     * Registers what the owner states names each instrument, an ISIN on file taking the days now stated for it (W-521, C2a) and
     * keeping its own where none are. Refused,
     * changing nothing, where {@link #register} refuses, or two ISINs of one code would share a day.
     */
    public void state(List<InstrumentAliasRequest> aliases) {
        List<InstrumentAliasRequest> toRegister = new ArrayList<>();
        for (InstrumentAliasRequest alias : aliases) {
            Optional<InstrumentAliasEntity> itsOwn = instrumentAliasRepository.findAlias(alias.kind(), alias.brokerName(), alias.value())
                    .filter(onFile -> alias.kind() == InstrumentAliasKind.ISIN && onFile.getStockCode().equals(alias.stockCode()));
            if (itsOwn.isEmpty()) {
                toRegister.add(alias);
            } else if (alias.validFrom() != null || alias.validTo() != null) {
                setDays(itsOwn.get(), IsinDays.of(alias));
            }
        }
        register(toRegister);
    }

    private void setDays(InstrumentAliasEntity alias, IsinDays days) {
        days.requireInOrder(alias.getValue());
        requireNoOverlap(alias.getValue(), days, alias.getStockCode(),
                instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, alias.getStockCode()), "nothing was changed");
        alias.setValidFrom(days.from());
        alias.setValidTo(days.to());
        instrumentAliasRepository.save(alias);
        applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        log.info("Instrument aliases: an ISIN's days set");
    }

    /**
     * The ISIN that was the code's on the day (W-521), by which a fund's charge profile is found when its code is the person's own
     * (W-452); empty when none was. Two at once is a registry the owner has not yet dated (runbook §1.38), refused naming both.
     */
    @Transactional(readOnly = true)
    public Optional<String> isinOn(String stockCode, LocalDate day) {
        return RegisteredAliases.of(importFileReads.isinAliases(stockCode,
                () -> instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode))).isinOn(stockCode, day);
    }

    /**
     * The ISIN a security traded or allotted under the code on the day carries (W-522, D-1298 C1a): the registry's in force then.
     * One the caller names must be that one; none in force is refused naming the code, the day and where to register it, so an ISIN
     * enters the app only through the registry.
     */
    @Transactional(readOnly = true)
    public String tradedIsin(String stockCode, LocalDate day, Optional<String> named) {
        String inForce = isinOn(stockCode, day).orElseThrow(() -> InstrumentRefusal.missing(
                InstrumentRefusal.Reason.ISIN_NOT_ON_FILE, stockCode, stockCode + " has no ISIN registered for "
                + day + "; confirm the instrument at " + CONFIRMATION_ROUTE));
        if (named.isPresent() && !named.get().equals(inForce)) {
            throw InstrumentRefusal.isinDiffers(stockCode, inForce,
                    "ISIN " + named.get() + " is not " + stockCode + "'s on " + day + "; the registry's is "
                    + inForce);
        }
        return inForce;
    }

    /**
     * Validates an ISIN's shape before storing it on a corporate action (W-523): no outer space, and the 12-character ISIN shape.
     */
    public void requireValidIsin(String isin) {
        requireAsWritten("isin", isin);
        if (!ISIN.matcher(isin).matches()) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.NOT_AN_ISIN, isin,
                    "Not an ISIN (two capital letters, nine capital letters or digits, a digit): " + isin);
        }
    }

    /**
     * Moves a stock code to a new ISIN from {@code effectiveDate} (W-523, D-1298): closes the ISIN in force the day before at
     * {@code effectiveDate - 1} and registers {@code toIsin} from {@code effectiveDate} open-ended. Idempotent when {@code toIsin}
     * is already on file for the code with those exact days; refused, changing nothing, on shape error, clash with another code,
     * two ISINs in force the day before, or overlap with another ISIN of the code on or after {@code effectiveDate}.
     */
    public void moveIsin(String stockCode, String toIsin, LocalDate effectiveDate) {
        requireAsWritten("stockCode", stockCode);
        requireValidIsin(toIsin);
        IsinDays targetDays = new IsinDays(effectiveDate, null);

        InstrumentAliasEntity existing = instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, toIsin).orElse(null);
        if (existing != null) {
            if (!existing.getStockCode().equals(stockCode)) {
                throw InstrumentEntryRefusal.ofIdentifiers(Reason.NAMES_ANOTHER_STOCK, List.of(stockCode, existing.getStockCode()), List.of(toIsin),
                        "ISIN " + toIsin + " already names " + existing.getStockCode()
                        + ", so it cannot name " + stockCode + "; nothing was changed.");
            }
            if (!IsinDays.of(existing).equals(targetDays)) {
                throw InstrumentEntryRefusal.ofIdentifiers(Reason.DAYS_DIFFER, List.of(stockCode), List.of(toIsin),
                        "ISIN " + toIsin + " is on file " + IsinDays.of(existing).describe() + ", not "
                        + targetDays.describe() + "; state its days at " + CONFIRMATION_ROUTE
                        + "; nothing was changed.");
            }
            return;
        }

        LocalDate previousDay = effectiveDate.minusDays(1);
        List<InstrumentAliasEntity> onFile = instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode);
        List<InstrumentAliasEntity> prior = onFile.stream().filter(alias -> IsinDays.of(alias).contains(previousDay)).toList();
        if (prior.size() > 1) {
            List<String> names = prior.stream().map(InstrumentAliasEntity::getValue).sorted().toList();
            throw InstrumentEntryRefusal.ofIdentifiers(Reason.ISINS_SHARE_A_DAY, List.of(stockCode), names,
                    "ISINs " + String.join(", ", names) + " are each " + stockCode + "'s on " + previousDay
                    + "; state their days at " + CONFIRMATION_ROUTE);
        }

        InstrumentAliasEntity closed = null;
        if (prior.size() == 1) {
            InstrumentAliasEntity old = prior.getFirst();
            if (old.getValidTo() == null || !old.getValidTo().isBefore(effectiveDate)) {
                old.setValidTo(previousDay);
                closed = old;
            }
        }
        requireNoOverlap(toIsin, targetDays, stockCode, onFile, "nothing was changed");
        if (closed != null) {
            instrumentAliasRepository.save(closed);
        }
        instrumentService.requireOnFile(Set.of(stockCode));
        instrumentAliasRepository.save(new InstrumentAliasEntity(null, InstrumentAliasKind.ISIN, null, toIsin, stockCode,
                effectiveDate, null, null));
        applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        log.info("Instrument aliases: moved {} to a new ISIN from {}", stockCode, effectiveDate);
    }

    /** Registers a newly issued ISIN (such as a demerged company's) from {@code validFrom} open-ended (W-523). */
    public void registerIsinFrom(String stockCode, String isin, LocalDate validFrom) {
        register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isin, stockCode, validFrom, null)));
    }

    private static void requireShape(InstrumentAliasRequest alias, Map<AliasKey, String> inThisList) {
        requireAsWritten("value", alias.value());
        requireAsWritten("stockCode", alias.stockCode());
        if (alias.kind().isBrokersOwn() && alias.brokerName() == null) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.BROKER_NEEDED, alias.value(),
                    "A " + alias.kind() + " is the broker's own, so it needs a broker: " + alias.value());
        }
        if (!alias.kind().isBrokersOwn() && alias.brokerName() != null) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.BROKER_NOT_EXPECTED, alias.value(),
                    "An " + alias.kind() + " is the instrument's at every broker, so it names no broker: " + alias.value());
        }
        if (alias.kind() == InstrumentAliasKind.ISIN && !ISIN.matcher(alias.value()).matches()) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.NOT_AN_ISIN, alias.value(),
                    "Not an ISIN (two capital letters, nine capital letters or digits, a digit): " + alias.value());
        }
        if (alias.kind() != InstrumentAliasKind.ISIN && (alias.validFrom() != null || alias.validTo() != null)) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.DAYS_NOT_EXPECTED, alias.value(),
                    "Only an ISIN has days; a " + alias.kind() + " is the instrument's for as long as it is written: "
                    + alias.value());
        }
        IsinDays.of(alias).requireInOrder(alias.value());
        String earlier = inThisList.putIfAbsent(new AliasKey(alias), alias.stockCode());
        if (earlier != null && !earlier.equals(alias.stockCode())) {
            throw InstrumentEntryRefusal.ofIdentifiers(Reason.NAMES_ANOTHER_STOCK, List.of(alias.stockCode(), earlier), List.of(alias.value()),
                    alias.kind() + " " + alias.value() + " is listed for both " + earlier + " and "
                    + alias.stockCode() + "; nothing was registered.");
        }
    }

    private static void requireAsWritten(String field, String text) {
        if (!text.equals(text.strip())) {
            throw InstrumentEntryRefusal.ofIdentifier(Reason.OUTER_SPACE, text,
                    field + " has a space before or after it, which no broker's file writes: '" + text + "'");
        }
    }

    /** Each ISIN about to be written against those on file for its code and those before it in the list. */
    private void requireOneIsinPerDay(List<InstrumentAliasEntity> toWrite) {
        List<InstrumentAliasEntity> earlierInList = new ArrayList<>();
        for (InstrumentAliasEntity alias : toWrite) {
            if (alias.getKind() != InstrumentAliasKind.ISIN) {
                continue;
            }
            List<InstrumentAliasEntity> others =
                    new ArrayList<>(instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, alias.getStockCode()));
            earlierInList.stream().filter(earlier -> earlier.getStockCode().equals(alias.getStockCode())).forEach(others::add);
            requireNoOverlap(alias.getValue(), IsinDays.of(alias), alias.getStockCode(), others, "nothing was registered");
            earlierInList.add(alias);
        }
    }

    private static void requireNoOverlap(String isin, IsinDays days, String stockCode, List<InstrumentAliasEntity> others,
            String outcome) {
        others.stream()
                .filter(other -> !other.getValue().equals(isin))
                .filter(other -> days.overlaps(IsinDays.of(other)))
                .findFirst()
                .ifPresent(other -> {
                    throw InstrumentEntryRefusal.ofIdentifiers(Reason.ISINS_SHARE_A_DAY, List.of(stockCode), List.of(isin, other.getValue()),
                            "ISIN " + isin + " (" + days.describe() + ") and ISIN " + other.getValue() + " ("
                            + IsinDays.of(other).describe() + ") would both be " + stockCode + "'s on the same day; " + outcome + ".");
                });
    }

    /** The days an ISIN was its code's, both inclusive; a null end is open (W-521, C1a). Every other kind has none. */
    record IsinDays(LocalDate from, LocalDate to) {

        static IsinDays of(InstrumentAliasEntity alias) {
            return new IsinDays(alias.getValidFrom(), alias.getValidTo());
        }

        static IsinDays of(InstrumentAliasRequest alias) {
            return new IsinDays(alias.validFrom(), alias.validTo());
        }

        boolean contains(LocalDate day) {
            return (from == null || !from.isAfter(day)) && (to == null || !to.isBefore(day));
        }

        boolean overlaps(IsinDays other) {
            return (from == null || other.to == null || !from.isAfter(other.to))
                    && (other.from == null || to == null || !other.from.isAfter(to));
        }

        void requireInOrder(String isin) {
            if (from != null && to != null && from.isAfter(to)) {
                throw InstrumentEntryRefusal.ofIdentifier(Reason.DAYS_OUT_OF_ORDER, isin, isin + ": validFrom " + from + " is after validTo " + to);
            }
        }

        String describe() {
            if (from == null && to == null) {
                return "on every day";
            }
            return (from == null ? "" : "from " + from) + (from != null && to != null ? " " : "") + (to == null ? "" : "to " + to);
        }
    }

    private record AliasKey(InstrumentAliasKind kind, BrokerName brokerName, String value) {

        AliasKey(InstrumentAliasRequest alias) {
            this(alias.kind(), alias.brokerName(), alias.value());
        }
    }
}
