package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentMaturityRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentMaturityResponse;
import com.thiru.wealthlens.portfolio.dto.MaturityRegistration;
import com.thiru.wealthlens.portfolio.entity.InstrumentMaturityEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentMaturityRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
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
 * The day each instrument matures, stated by the owner (W-540q12, D-1628): a fact of the bond, so it is kept once here and read for
 * every lot, however the lot came. Strict: a day on file is never changed by a second post, which is refused naming the stock code.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentMaturityService {

    private final InstrumentMaturityRepository instrumentMaturityRepository;

    /** Writes each maturity not on file and skips each on file with the same day; any refusal refuses the whole list. */
    public MaturityRegistration register(List<InstrumentMaturityRequest> maturities) {
        requireOncePerList(maturities);
        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<InstrumentMaturityEntity> toWrite = new ArrayList<>();
        for (InstrumentMaturityRequest maturity : maturities) {
            Optional<LocalDate> onFile = registered(maturity.stockCode());
            if (onFile.isEmpty()) {
                toWrite.add(new InstrumentMaturityEntity(null, maturity.stockCode(), maturity.maturesOn(), null));
                created.add(maturity.stockCode());
            } else if (onFile.get().equals(maturity.maturesOn())) {
                skipped.add(maturity.stockCode());
            } else {
                throw new BadRequestException(maturity.stockCode() + " is already registered to mature on " + onFile.get()
                        + ", so it cannot mature on " + maturity.maturesOn() + "; nothing was registered.");
            }
        }
        instrumentMaturityRepository.saveAll(toWrite);
        log.info("Maturities: {} registered, {} already on file", created.size(), skipped.size());
        return new MaturityRegistration(created, skipped);
    }

    /**
     * The day the instrument matures: the one registered, or the one a trade or lot recorded; empty where neither is known.
     *
     * @throws BadRequestException where the two differ, since either could be the wrong one
     */
    @Transactional(readOnly = true)
    public Optional<LocalDate> maturityOf(String stockCode, Optional<LocalDate> recorded) {
        Optional<LocalDate> onFile = registered(stockCode);
        if (onFile.isPresent() && recorded.isPresent() && !onFile.equals(recorded)) {
            throw new BadRequestException(stockCode + " is registered to mature on " + onFile.get() + ", but a trade of it says "
                    + recorded.get() + "; correct the one that is wrong");
        }
        return onFile.or(() -> recorded);
    }

    /** The registered day alone; empty when the owner has not registered one. */
    @Transactional(readOnly = true)
    public Optional<LocalDate> registered(String stockCode) {
        return instrumentMaturityRepository.findByStockCode(stockCode).map(InstrumentMaturityEntity::getMaturesOn);
    }

    /** Every registered maturity, by stock code. */
    @Transactional(readOnly = true)
    public Page<InstrumentMaturityResponse> maturities(Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("stockCode"));
        return instrumentMaturityRepository.findAll(ordered).map(InstrumentMaturityResponse::from);
    }

    private static void requireOncePerList(List<InstrumentMaturityRequest> maturities) {
        Set<String> seen = new HashSet<>();
        for (InstrumentMaturityRequest maturity : maturities) {
            if (!seen.add(maturity.stockCode())) {
                throw new BadRequestException(maturity.stockCode() + " is listed twice; nothing was registered.");
            }
        }
    }
}
