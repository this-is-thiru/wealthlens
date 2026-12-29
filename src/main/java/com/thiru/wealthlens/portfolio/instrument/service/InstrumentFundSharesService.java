package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.FundSharesRegistration;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesResponse;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentFundSharesRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each fund's holdings shares per tax year (W-437a, D-1073), the facts a mutual-fund sale's term and rate turn on, copied by the
 * owner from the fund's factsheet. Strict: a share on file is never changed by a second post, which is refused naming it.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
@NamedInterface(name = "instruments", propagate = false)
public class InstrumentFundSharesService {

    private final InstrumentFundSharesRepository instrumentFundSharesRepository;
    private final InstrumentService instrumentService;

    /** Writes each fund and year not on file and skips each on file with the same shares; any refusal refuses the whole list. */
    public FundSharesRegistration register(List<InstrumentFundSharesRequest> funds) {
        requireOncePerList(funds);
        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<InstrumentFundSharesEntity> toWrite = new ArrayList<>();
        for (InstrumentFundSharesRequest fund : funds) {
            FundShares shares = sharesOf(fund);
            Optional<InstrumentFundSharesEntity> onFile =
                    instrumentFundSharesRepository.findByStockCodeAndTaxYear(fund.stockCode(), fund.taxYear());
            if (onFile.isEmpty()) {
                toWrite.add(new InstrumentFundSharesEntity(null, fund.stockCode(), fund.taxYear(), shares.listedEquityBasisPoints(),
                        shares.debtAndMoneyMarketBasisPoints(), shares.exchangeTradedFundUnitsBasisPoints(),
                        shares.exchangeTradedFundEquityBasisPoints(), shares.debtFundUnitsBasisPoints(), null));
                created.add(fund.describe());
            } else if (onFile.get().shares().equals(shares)) {
                skipped.add(fund.describe());
            } else {
                throw StockFactRefusal.ofYear(Reason.ANOTHER_ON_FILE, fund, fund.describe() + " already holds " + onFile.get().shares()
                        + ", so it cannot hold " + shares + "; nothing was registered.");
            }
        }
        instrumentService.requireOnFile(toWrite.stream().map(InstrumentFundSharesEntity::getStockCode).collect(Collectors.toSet()));
        instrumentFundSharesRepository.saveAll(toWrite);
        log.info("Fund shares: {} registered, {} already on file", created.size(), skipped.size());
        return new FundSharesRegistration(created, skipped);
    }

    /** The fund's shares for the tax year holding {@code year}; empty when the owner has not registered them. */
    @Transactional(readOnly = true)
    public Optional<FundShares> sharesFor(String stockCode, FinancialYear year) {
        return instrumentFundSharesRepository.findByStockCodeAndTaxYear(stockCode, year.label())
                .map(InstrumentFundSharesEntity::shares);
    }

    /** Every year's shares of each fund, by stock code; a fund with none registered is left out. */
    @Transactional(readOnly = true)
    public Map<String, Map<FinancialYear, FundShares>> sharesByYear(Collection<String> stockCodes) {
        return instrumentFundSharesRepository.findByStockCodeIn(stockCodes).stream()
                .collect(Collectors.groupingBy(InstrumentFundSharesEntity::getStockCode,
                        Collectors.toMap(shares -> FinancialYear.parse(shares.getTaxYear()), InstrumentFundSharesEntity::shares)));
    }

    /** The fund's shares for {@code year}, or for the latest year before it; empty when none of them is registered. */
    @Transactional(readOnly = true)
    public Optional<FundShares> latestSharesFor(String stockCode, FinancialYear year) {
        return instrumentFundSharesRepository.findFirstByStockCodeAndTaxYearLessThanEqualOrderByTaxYearDesc(stockCode, year.label())
                .map(InstrumentFundSharesEntity::shares);
    }

    /** Every fund's shares, by fund then year. */
    @Transactional(readOnly = true)
    public Page<InstrumentFundSharesResponse> funds(Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("stockCode", "taxYear"));
        return instrumentFundSharesRepository.findAll(ordered).map(InstrumentFundSharesResponse::from);
    }

    private static FundShares sharesOf(InstrumentFundSharesRequest fund) {
        if (FinancialYear.ofLabel(fund.taxYear()).isEmpty()) {
            throw StockFactRefusal.ofYear(Reason.TAX_YEAR_NOT_READ, fund,
                    "taxYear is a tax year written as 2025-2026, not '" + fund.taxYear() + "': " + fund.stockCode());
        }
        try {
            return fund.shares();
        } catch (IllegalArgumentException outOfRange) {
            throw StockFactRefusal.ofYear(Reason.SHARE_OUT_OF_RANGE, fund, fund.describe() + ": " + outOfRange.getMessage());
        }
    }

    private static void requireOncePerList(List<InstrumentFundSharesRequest> funds) {
        Set<String> seen = new HashSet<>();
        for (InstrumentFundSharesRequest fund : funds) {
            if (!seen.add(fund.describe())) {
                throw StockFactRefusal.ofYear(Reason.LISTED_TWICE, fund, fund.describe() + " is listed twice; nothing was registered.");
            }
        }
    }
}
