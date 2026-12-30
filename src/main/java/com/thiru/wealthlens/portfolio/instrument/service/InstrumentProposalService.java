package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals.OnFile;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals.Unsettled;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.UnsettledReason;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.instrument.service.parser.InstrumentList;
import com.thiru.wealthlens.portfolio.instrument.service.parser.InstrumentListReader;
import com.thiru.wealthlens.portfolio.instrument.service.parser.ListedInstrument;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Reads the exchanges' and AMFI's own lists and proposes what each instrument on file, or named by a held trade, is (W-650c, W-650d,
 * D-1631), matched by ISIN alone: a name or a symbol can be another company's. It stores nothing; the app never fetches a list itself.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class InstrumentProposalService {

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;
    private final PendingTradeRepository pendingTradeRepository;

    public InstrumentProposals propose(List<MultipartFile> files) {
        Map<String, List<ListedInstrument>> listedByIsin = files.stream().flatMap(file -> read(file).stream())
                .collect(Collectors.groupingBy(ListedInstrument::isin));
        Map<String, List<InstrumentAliasEntity>> aliases = instrumentAliasRepository.findAll().stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
        Answer answer = new Answer();
        Set<String> stockCodes = new HashSet<>();
        List<InstrumentEntity> instruments = instrumentRepository.findAll(Sort.by("stockCode"));
        for (InstrumentEntity instrument : instruments) {
            stockCodes.add(instrument.getStockCode());
            List<InstrumentAliasEntity> onFile = aliases.getOrDefault(instrument.getStockCode(), List.of());
            List<ListedInstrument> listed = onFile.stream().filter(alias -> alias.getKind() == InstrumentAliasKind.ISIN)
                    .flatMap(isin -> listedByIsin.getOrDefault(isin.getValue(), List.of()).stream()).toList();
            answer.settle(instrument, listed, newIdentifiers(listed, onFile));
        }
        pendingTradeRepository.findUnknownInstruments(PendingTradeStatus.PENDING, InstrumentAliasKind.ISIN).forEach(isin ->
                proposeNew(isin, listedByIsin.getOrDefault(isin, List.of()), stockCodes, answer));
        Set<String> proposed = answer.proposals.stream().map(InstrumentConfirmationRequest::stockCode).collect(Collectors.toSet());
        return new InstrumentProposals(answer.proposals, answer.unsettled, answer.unchanged, instruments.stream()
                .filter(instrument -> proposed.contains(instrument.getStockCode()))
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, OnFile::of)));
    }

    /** A stock only held trades name yet: under NSE's symbol, or a fund's name, which is what the app keeps its funds by (W-650d). */
    private static void proposeNew(String isin, List<ListedInstrument> listed, Set<String> stockCodes, Answer answer) {
        Optional<String> stockCode = listed.stream().filter(row -> row.identifierKind() == InstrumentAliasKind.NSE_SYMBOL)
                .map(ListedInstrument::identifier).findFirst().or(() -> nameIn(InstrumentList.AMFI, listed));
        if (stockCode.isEmpty()) {
            answer.unsettled.add(Unsettled.of(isin, UnsettledReason.HELD_ISIN_NOT_LISTED,
                    "A held trade names this ISIN, and neither NSE's nor AMFI's lists sent do"));
        } else if (!stockCodes.add(stockCode.get())) {
            answer.unsettled.add(new Unsettled(isin, "A held trade names this ISIN; the lists call it " + stockCode.get()
                    + ", which is on file with another", UnsettledReason.STOCK_CODE_TAKEN, List.of(), stockCode));
        } else {
            List<Identifier> identifiers = new ArrayList<>(List.of(new Identifier(InstrumentAliasKind.ISIN, null, isin, null, null)));
            identifiers.addAll(newIdentifiers(listed, List.of()));
            answer.settle(InstrumentEntity.of(stockCode.get()), listed, identifiers);
        }
    }

    private static final class Answer {

        private final List<InstrumentConfirmationRequest> proposals = new ArrayList<>();
        private final List<Unsettled> unsettled = new ArrayList<>();
        private int unchanged;

        private void settle(InstrumentEntity instrument, List<ListedInstrument> listed, List<Identifier> identifiers) {
            List<InstrumentKind> kinds = Stream.concat(listed.stream().map(ListedInstrument::kind),
                    Stream.of(instrument).map(InstrumentEntity::getKind)).filter(Objects::nonNull).distinct().toList();
            Optional<Unsettled> problem = problem(instrument.getStockCode(), listed, kinds);
            if (problem.isPresent()) {
                unsettled.add(problem.get());
                return;
            }
            InstrumentConfirmationRequest proposal = new InstrumentConfirmationRequest(instrument.getStockCode(), name(instrument, listed),
                    kinds.getFirst(), category(listed), underlying(instrument, listed).orElse(null), identifiers, null, null);
            if (isConfirmedAs(instrument, proposal)) {
                unchanged++;
            } else {
                proposals.add(proposal);
            }
        }
    }

    /** Why the lists cannot settle the instrument, its kind on file counting as one of them; empty where they can. */
    private static Optional<Unsettled> problem(String stockCode, List<ListedInstrument> listed, List<InstrumentKind> kinds) {
        if (listed.isEmpty()) {
            return Optional.of(Unsettled.of(stockCode, UnsettledReason.NOT_LISTED, "None of its ISINs is in the lists sent"));
        }
        if (kinds.isEmpty()) {
            return Optional.of(Unsettled.of(stockCode, UnsettledReason.KIND_NOT_STATED, "Only a list that does not say its kind names it"));
        }
        if (kinds.size() > 1) {
            return Optional.of(new Unsettled(stockCode, "Its kind is given as each of " + kinds, UnsettledReason.KINDS_DIFFER, kinds, Optional.empty()));
        }
        return Optional.empty();
    }

    /**
     * A name the owner has confirmed stays; else AMFI's or NSE's full name, the name on file, and last a short one: BSE cuts names off and
     * NSE's list of exchange-traded funds abbreviates them.
     */
    private static String name(InstrumentEntity instrument, List<ListedInstrument> listed) {
        Optional<String> onFile = Optional.ofNullable(instrument.getName());
        if (instrument.getConfirmedAt() != null) {
            return onFile.orElseThrow();
        }
        return nameIn(InstrumentList.AMFI, listed).or(() -> nameIn(InstrumentList.NSE_SECURITIES, listed)).or(() -> onFile)
                .or(() -> nameIn(InstrumentList.NSE_ETFS, listed)).or(() -> nameIn(InstrumentList.BSE_DAILY, listed)).orElseThrow();
    }

    private static Optional<String> nameIn(InstrumentList list, List<ListedInstrument> listed) {
        return listed.stream().filter(row -> row.list() == list).map(ListedInstrument::name).findFirst();
    }

    /** NSE's word for an exchange-traded fund before AMFI's, whose older heading for most of them is only "Other ETFs". */
    private static String category(List<ListedInstrument> listed) {
        List<ListedInstrument> naming = listed.stream().filter(row -> row.category() != null).toList();
        return naming.stream().filter(row -> row.list() == InstrumentList.NSE_ETFS).findFirst().or(() -> naming.stream().findFirst())
                .map(ListedInstrument::category).orElse(null);
    }

    /** What the owner confirmed stays; else NSE's word before AMFI's. Empty for a fund whose list does not settle it, which the owner states. */
    private static Optional<Underlying> underlying(InstrumentEntity instrument, List<ListedInstrument> listed) {
        return Optional.ofNullable(instrument.getFundUnderlying()).or(() -> listed.stream().filter(row -> row.underlying() != null)
                .min(Comparator.comparing(row -> row.list() != InstrumentList.NSE_ETFS)).map(ListedInstrument::underlying));
    }

    private static List<Identifier> newIdentifiers(List<ListedInstrument> listed, List<InstrumentAliasEntity> onFile) {
        return listed.stream().filter(row -> row.identifier() != null)
                .filter(row -> onFile.stream().noneMatch(alias -> alias.getKind() == row.identifierKind()
                        && alias.getValue().equals(row.identifier())))
                .map(row -> new Identifier(row.identifierKind(), null, row.identifier(), null, null)).distinct().toList();
    }

    private static boolean isConfirmedAs(InstrumentEntity instrument, InstrumentConfirmationRequest proposal) {
        return instrument.getConfirmedAt() != null && instrument.underlying().isPresent() && Objects.equals(instrument.getCategory(), proposal.category())
                && proposal.identifiers().isEmpty();
    }

    private static List<ListedInstrument> read(MultipartFile file) {
        try {
            return InstrumentListReader.read(file.getOriginalFilename(), new String(file.getBytes(), StandardCharsets.UTF_8));
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }
}
