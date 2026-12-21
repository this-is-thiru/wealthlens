package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BusinessTrustRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBusinessTrustRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentBusinessTrustResponse;
import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentBusinessTrustEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentBusinessTrustRepository;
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
 * Each business-trust unit's registered kind (REIT or InvIT; W-600, D-1501), kept by the owner so its sales reach the tax side as
 * {@code BUSINESS_TRUST} while its trades, lots and broker charges stay {@code EQUITY}. Strict: a kind on file is never changed by
 * a second post, which is refused naming the stock code.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentBusinessTrustService {

    private final InstrumentBusinessTrustRepository instrumentBusinessTrustRepository;

    /** Writes each unit not on file and skips each on file with the same kind; any refusal refuses the whole list. */
    public BusinessTrustRegistration register(List<InstrumentBusinessTrustRequest> trusts) {
        requireOncePerList(trusts);
        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<InstrumentBusinessTrustEntity> toWrite = new ArrayList<>();
        for (InstrumentBusinessTrustRequest trust : trusts) {
            Optional<InstrumentBusinessTrustEntity> onFile = instrumentBusinessTrustRepository.findByStockCode(trust.stockCode());
            if (onFile.isEmpty()) {
                toWrite.add(new InstrumentBusinessTrustEntity(null, trust.stockCode(), trust.kind(), null));
                created.add(trust.stockCode());
            } else if (onFile.get().getKind() == trust.kind()) {
                skipped.add(trust.stockCode());
            } else {
                throw new BadRequestException(trust.stockCode() + " is already registered as " + onFile.get().getKind()
                        + ", so it cannot be registered as " + trust.kind() + "; nothing was registered.");
            }
        }
        instrumentBusinessTrustRepository.saveAll(toWrite);
        log.info("Business trusts: {} registered, {} already on file", created.size(), skipped.size());
        return new BusinessTrustRegistration(created, skipped);
    }

    /** The instrument's registered business-trust kind; empty when it is not registered as one. */
    @Transactional(readOnly = true)
    public Optional<BusinessTrustKind> kindFor(String stockCode) {
        return instrumentBusinessTrustRepository.findByStockCode(stockCode).map(InstrumentBusinessTrustEntity::getKind);
    }

    /** Every registered business-trust unit, by stock code. */
    @Transactional(readOnly = true)
    public Page<InstrumentBusinessTrustResponse> trusts(Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("stockCode"));
        return instrumentBusinessTrustRepository.findAll(ordered).map(InstrumentBusinessTrustResponse::from);
    }

    /** Removes a registered business-trust unit; refused when the stock code is not registered. */
    public void remove(String stockCode) {
        InstrumentBusinessTrustEntity existing = instrumentBusinessTrustRepository.findByStockCode(stockCode)
                .orElseThrow(() -> new BadRequestException(stockCode + " is not registered as a business trust."));
        instrumentBusinessTrustRepository.delete(existing);
        log.info("Business trusts: removed {}", stockCode);
    }

    private static void requireOncePerList(List<InstrumentBusinessTrustRequest> trusts) {
        Set<String> seen = new HashSet<>();
        for (InstrumentBusinessTrustRequest trust : trusts) {
            if (!seen.add(trust.stockCode())) {
                throw new BadRequestException(trust.stockCode() + " is listed twice; nothing was registered.");
            }
        }
    }
}
