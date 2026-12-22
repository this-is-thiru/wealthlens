package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasResponse;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.dto.IsinValidityRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.service.intake.ImportFileReads;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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

    private static final String VALIDITY_ROUTE = "PUT /api/v1/admin/portfolio/instrument-aliases/isins/%s/validity";

    private final InstrumentAliasRepository instrumentAliasRepository;
    private final ImportFileReads importFileReads;
    private final ApplicationEventPublisher applicationEventPublisher;

    /**
     * Writes each alias not yet on file and skips each already naming the same code. Any refusal refuses the whole list, so a
     * correction is never half applied.
     */
    public InstrumentAliasRegistration register(List<InstrumentAliasRequest> aliases) {
        Map<AliasKey, String> inThisList = new HashMap<>();
        aliases.forEach(alias -> requireShape(alias, inThisList));

        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<InstrumentAliasEntity> toWrite = new ArrayList<>();
        for (InstrumentAliasRequest alias : aliases) {
            InstrumentAliasEntity onFile =
                    instrumentAliasRepository.findAlias(alias.kind(), alias.brokerName(), alias.value()).orElse(null);
            if (onFile == null) {
                toWrite.add(new InstrumentAliasEntity(null, alias.kind(), alias.brokerName(), alias.value(), alias.stockCode(),
                        alias.validFrom(), alias.validTo(), null));
                created.add(alias.describe());
            } else if (!onFile.getStockCode().equals(alias.stockCode())) {
                throw new BadRequestException(alias.kind() + " " + alias.value() + " already names " + onFile.getStockCode()
                        + ", so it cannot name " + alias.stockCode() + "; nothing was registered.");
            } else if (!IsinDays.of(onFile).equals(IsinDays.of(alias))) {
                throw new BadRequestException(alias.describe() + " is on file " + IsinDays.of(onFile).describe() + ", not "
                        + IsinDays.of(alias).describe() + "; change its days at " + VALIDITY_ROUTE.formatted(alias.value())
                        + "; nothing was registered.");
            } else {
                skipped.add(alias.describe());
            }
        }
        requireOneIsinPerDay(toWrite);
        instrumentAliasRepository.saveAll(toWrite);
        if (!toWrite.isEmpty()) {
            applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        }
        log.info("Instrument aliases: {} registered, {} already on file", created.size(), skipped.size());
        return new InstrumentAliasRegistration(created, skipped);
    }

    /** The stock code a value names, as the file writes it; empty when the owner has not registered it. */
    @Transactional(readOnly = true)
    public Optional<String> stockCodeOf(InstrumentAliasKind kind, BrokerName brokerName, String value) {
        return instrumentAliasRepository.findAlias(kind, brokerName, value).map(InstrumentAliasEntity::getStockCode);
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

    /**
     * The stock code a scrip code or broker symbol names, when every non-ISIN alias carrying that value names one code
     * (W-540q2); empty when none is registered or brokers disagree.
     */
    @Transactional(readOnly = true)
    public Optional<String> stockCodeOfValue(String value) {
        List<String> codes = instrumentAliasRepository.findByValue(value).stream()
                .filter(alias -> alias.getKind() != InstrumentAliasKind.ISIN)
                .map(InstrumentAliasEntity::getStockCode).distinct().toList();
        return codes.size() == 1 ? Optional.of(codes.getFirst()) : Optional.empty();
    }

    /**
     * The days a registered ISIN was its code's (W-521, C2a), from a corporate action's notice. Refused, changing nothing, when the
     * start is after the end, the ISIN is not registered, or another ISIN of the code would then be its code's on one of those days.
     */
    public InstrumentAliasResponse setValidity(String isin, IsinValidityRequest validity) {
        IsinDays days = new IsinDays(validity.validFrom(), validity.validTo());
        days.requireInOrder(isin);
        InstrumentAliasEntity alias = instrumentAliasRepository.findAlias(InstrumentAliasKind.ISIN, null, isin)
                .orElseThrow(() -> new BadRequestException("ISIN " + isin + " is not registered; register it at POST"
                        + " /api/v1/admin/portfolio/instrument-aliases"));
        requireNoOverlap(isin, days, alias.getStockCode(),
                instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, alias.getStockCode()), "nothing was changed");
        alias.setValidFrom(days.from());
        alias.setValidTo(days.to());
        instrumentAliasRepository.save(alias);
        applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        log.info("Instrument aliases: an ISIN's days set");
        return InstrumentAliasResponse.from(alias);
    }

    /**
     * The ISIN that was the code's on the day (W-521), by which a fund's charge profile is found when its code is the person's own
     * (W-452); empty when none was. Two at once is a registry the owner has not yet dated (runbook §1.38), refused naming both.
     */
    @Transactional(readOnly = true)
    public Optional<String> isinOn(String stockCode, LocalDate day) {
        List<String> inForce = importFileReads.isinAliases(stockCode,
                () -> instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode)).stream()
                .filter(isin -> IsinDays.of(isin).contains(day))
                .map(InstrumentAliasEntity::getValue).sorted().toList();
        if (inForce.size() > 1) {
            throw new BadRequestException("ISINs " + String.join(", ", inForce) + " are each " + stockCode + "'s on " + day
                    + "; set their days at " + VALIDITY_ROUTE.formatted("<isin>"));
        }
        return inForce.stream().findFirst();
    }

    /**
     * The ISIN a security traded or allotted under the code on the day carries (W-522, D-1298 C1a): the registry's in force then.
     * One the caller names must be that one; none in force is refused naming the code, the day and where to register it, so an ISIN
     * enters the app only through the registry.
     */
    @Transactional(readOnly = true)
    public String tradedIsin(String stockCode, LocalDate day, Optional<String> named) {
        String inForce = isinOn(stockCode, day).orElseThrow(() -> new BadRequestException(stockCode + " has no ISIN registered for "
                + day + "; register it at POST /api/v1/admin/portfolio/instrument-aliases"));
        if (named.isPresent() && !named.get().equals(inForce)) {
            throw new BadRequestException("ISIN " + named.get() + " is not " + stockCode + "'s on " + day + "; the registry's is "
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
            throw new BadRequestException("Not an ISIN (two capital letters, nine capital letters or digits, a digit): " + isin);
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
                throw new BadRequestException("ISIN " + toIsin + " already names " + existing.getStockCode()
                        + ", so it cannot name " + stockCode + "; nothing was changed.");
            }
            if (!IsinDays.of(existing).equals(targetDays)) {
                throw new BadRequestException("ISIN " + toIsin + " is on file " + IsinDays.of(existing).describe() + ", not "
                        + targetDays.describe() + "; change its days at " + VALIDITY_ROUTE.formatted(toIsin)
                        + "; nothing was changed.");
            }
            return;
        }

        LocalDate previousDay = effectiveDate.minusDays(1);
        List<InstrumentAliasEntity> onFile = instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode);
        List<InstrumentAliasEntity> prior = onFile.stream().filter(alias -> IsinDays.of(alias).contains(previousDay)).toList();
        if (prior.size() > 1) {
            List<String> names = prior.stream().map(InstrumentAliasEntity::getValue).sorted().toList();
            throw new BadRequestException("ISINs " + String.join(", ", names) + " are each " + stockCode + "'s on " + previousDay
                    + "; set their days at " + VALIDITY_ROUTE.formatted("<isin>"));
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
        instrumentAliasRepository.save(new InstrumentAliasEntity(null, InstrumentAliasKind.ISIN, null, toIsin, stockCode,
                effectiveDate, null, null));
        applicationEventPublisher.publishEvent(new InstrumentAliasesRegistered());
        log.info("Instrument aliases: moved {} to a new ISIN from {}", stockCode, effectiveDate);
    }

    /** Registers a newly issued ISIN (such as a demerged company's) from {@code validFrom} open-ended (W-523). */
    public void registerIsinFrom(String stockCode, String isin, LocalDate validFrom) {
        register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isin, stockCode, validFrom, null)));
    }

    /** Every alias, by stock code then value, so the owner reads one instrument's together. */
    @Transactional(readOnly = true)
    public Page<InstrumentAliasResponse> aliases(Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("stockCode", "value", "kind", "brokerName"));
        return instrumentAliasRepository.findAll(ordered).map(InstrumentAliasResponse::from);
    }

    private static void requireShape(InstrumentAliasRequest alias, Map<AliasKey, String> inThisList) {
        requireAsWritten("value", alias.value());
        requireAsWritten("stockCode", alias.stockCode());
        if (alias.kind().isBrokersOwn() && alias.brokerName() == null) {
            throw new BadRequestException("A " + alias.kind() + " is the broker's own, so it needs a broker: " + alias.value());
        }
        if (alias.kind() == InstrumentAliasKind.ISIN && alias.brokerName() != null) {
            throw new BadRequestException("An ISIN is the instrument's at every broker, so it names no broker: " + alias.value());
        }
        if (alias.kind() == InstrumentAliasKind.ISIN && !ISIN.matcher(alias.value()).matches()) {
            throw new BadRequestException("Not an ISIN (two capital letters, nine capital letters or digits, a digit): " + alias.value());
        }
        if (alias.kind() != InstrumentAliasKind.ISIN && (alias.validFrom() != null || alias.validTo() != null)) {
            throw new BadRequestException("Only an ISIN has days; a " + alias.kind() + " is the broker's for as long as it writes it: "
                    + alias.value());
        }
        IsinDays.of(alias).requireInOrder(alias.value());
        String earlier = inThisList.putIfAbsent(new AliasKey(alias), alias.stockCode());
        if (earlier != null && !earlier.equals(alias.stockCode())) {
            throw new BadRequestException(alias.kind() + " " + alias.value() + " is listed for both " + earlier + " and "
                    + alias.stockCode() + "; nothing was registered.");
        }
    }

    private static void requireAsWritten(String field, String text) {
        if (!text.equals(text.strip())) {
            throw new BadRequestException(field + " has a space before or after it, which no broker's file writes: '" + text + "'");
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
                    throw new BadRequestException("ISIN " + isin + " (" + days.describe() + ") and ISIN " + other.getValue() + " ("
                            + IsinDays.of(other).describe() + ") would both be " + stockCode + "'s on the same day; " + outcome + ".");
                });
    }

    /** The days an ISIN was its code's, both inclusive; a null end is open (W-521, C1a). Every other kind has none. */
    private record IsinDays(LocalDate from, LocalDate to) {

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
                throw new BadRequestException(isin + ": validFrom " + from + " is after validTo " + to);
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
