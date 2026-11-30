package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BondFacts;
import com.thiru.wealthlens.portfolio.dto.BondFactsRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBondFactsRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentBondFactsResponse;
import com.thiru.wealthlens.portfolio.entity.InstrumentBondFactsEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentBondFactsRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each bond or debenture's facts (W-437c, D-1088), the facts its sale's term turns on, stated by the owner. Strict: facts on file
 * are never changed by a second post, which is refused naming the bond (D-1088 Q2).
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentBondFactsService {

    private final InstrumentBondFactsRepository instrumentBondFactsRepository;

    /** Writes each bond not on file and skips each on file with the same facts; any refusal refuses the whole list. */
    public BondFactsRegistration register(List<InstrumentBondFactsRequest> bonds) {
        requireOncePerList(bonds);
        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<InstrumentBondFactsEntity> toWrite = new ArrayList<>();
        for (InstrumentBondFactsRequest bond : bonds) {
            BondFacts facts = bond.facts();
            Optional<InstrumentBondFactsEntity> onFile = instrumentBondFactsRepository.findByStockCode(bond.stockCode());
            if (onFile.isEmpty()) {
                toWrite.add(new InstrumentBondFactsEntity(null, bond.stockCode(), facts.listed(), facts.marketLinked(), null));
                created.add(bond.stockCode());
            } else if (onFile.get().facts().equals(facts)) {
                skipped.add(bond.stockCode());
            } else {
                throw new BadRequestException(bond.stockCode() + " already holds " + onFile.get().facts()
                        + ", so it cannot hold " + facts + "; nothing was registered.");
            }
        }
        instrumentBondFactsRepository.saveAll(toWrite);
        log.info("Bond facts: {} registered, {} already on file", created.size(), skipped.size());
        return new BondFactsRegistration(created, skipped);
    }

    /** The bond's facts; empty when the owner has not registered them. */
    @Transactional(readOnly = true)
    public Optional<BondFacts> factsFor(String stockCode) {
        return instrumentBondFactsRepository.findByStockCode(stockCode).map(InstrumentBondFactsEntity::facts);
    }

    /** Every bond's facts, by stock code. */
    @Transactional(readOnly = true)
    public Page<InstrumentBondFactsResponse> bonds(Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("stockCode"));
        return instrumentBondFactsRepository.findAll(ordered).map(InstrumentBondFactsResponse::from);
    }

    private static void requireOncePerList(List<InstrumentBondFactsRequest> bonds) {
        Set<String> seen = new HashSet<>();
        for (InstrumentBondFactsRequest bond : bonds) {
            if (!seen.add(bond.stockCode())) {
                throw new BadRequestException(bond.stockCode() + " is listed twice; nothing was registered.");
            }
        }
    }
}
