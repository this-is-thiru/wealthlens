package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.dto.InstrumentProposals;
import com.thiru.wealthlens.portfolio.dto.InstrumentProposals.Unsettled;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.service.parser.InstrumentList;
import com.thiru.wealthlens.portfolio.service.parser.InstrumentListReader;
import com.thiru.wealthlens.portfolio.service.parser.ListedInstrument;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Reads the exchanges' and AMFI's own lists and proposes what each instrument on file is (W-650c, D-1631), matched by ISIN alone: a name
 * or a symbol can be another company's. It stores nothing; the app never fetches a list itself.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class InstrumentProposalService {

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;

    public InstrumentProposals propose(List<MultipartFile> files) {
        Map<String, List<ListedInstrument>> listedByIsin = files.stream().flatMap(file -> read(file).stream())
                .collect(Collectors.groupingBy(ListedInstrument::isin));
        Map<String, List<InstrumentAliasEntity>> aliases = instrumentAliasRepository.findAll().stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
        List<InstrumentConfirmationRequest> proposals = new ArrayList<>();
        List<Unsettled> unsettled = new ArrayList<>();
        int unchanged = 0;
        for (InstrumentEntity instrument : instrumentRepository.findAll(Sort.by("stockCode"))) {
            List<InstrumentAliasEntity> onFile = aliases.getOrDefault(instrument.getStockCode(), List.of());
            List<ListedInstrument> listed = onFile.stream().filter(alias -> alias.getKind() == InstrumentAliasKind.ISIN)
                    .flatMap(isin -> listedByIsin.getOrDefault(isin.getValue(), List.of()).stream()).toList();
            List<InstrumentKind> kinds = Stream.concat(listed.stream().map(ListedInstrument::kind),
                    Stream.of(instrument).map(InstrumentEntity::getKind)).filter(Objects::nonNull).distinct().toList();
            Optional<String> problem = problem(instrument, listed, kinds);
            if (problem.isPresent()) {
                unsettled.add(new Unsettled(instrument.getStockCode(), problem.get()));
                continue;
            }
            InstrumentConfirmationRequest proposal = new InstrumentConfirmationRequest(instrument.getStockCode(), name(instrument, listed),
                    kinds.getFirst(), category(listed), newIdentifiers(listed, onFile));
            if (isConfirmedAs(instrument, proposal)) {
                unchanged++;
            } else {
                proposals.add(proposal);
            }
        }
        return new InstrumentProposals(proposals, unsettled, unchanged);
    }

    /** Why the lists cannot settle the instrument, its kind on file counting as one of them; empty where they can. */
    private static Optional<String> problem(InstrumentEntity instrument, List<ListedInstrument> listed, List<InstrumentKind> kinds) {
        if (listed.isEmpty()) {
            return Optional.of("None of its ISINs is in the lists sent");
        }
        if (kinds.isEmpty()) {
            return Optional.of("Only a list that does not say its kind names it");
        }
        if (kinds.size() > 1) {
            return Optional.of("Its kind is given as each of " + kinds);
        }
        if (instrument.getAssetType() != null && instrument.getAssetType() != kinds.getFirst().assetType()) {
            return Optional.of("Its trades are recorded as " + instrument.getAssetType() + ", but the lists say " + kinds.getFirst());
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

    private static List<Identifier> newIdentifiers(List<ListedInstrument> listed, List<InstrumentAliasEntity> onFile) {
        return listed.stream().filter(row -> row.identifier() != null)
                .filter(row -> onFile.stream().noneMatch(alias -> alias.getKind() == row.identifierKind()
                        && alias.getValue().equals(row.identifier())))
                .map(row -> new Identifier(row.identifierKind(), null, row.identifier(), null, null)).distinct().toList();
    }

    private static boolean isConfirmedAs(InstrumentEntity instrument, InstrumentConfirmationRequest proposal) {
        return instrument.getConfirmedAt() != null && Objects.equals(instrument.getCategory(), proposal.category())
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
