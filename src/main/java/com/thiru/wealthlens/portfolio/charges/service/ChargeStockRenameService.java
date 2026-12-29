package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.engine.ChargeInstrumentResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The charge side of a name or symbol change (W-356, D-1174): a scheme's charge profile and every recorded charge move to the
 * new code, so a later trade under the new code is priced with the scheme's exit load and a charge reads under the code its
 * lot now carries.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class ChargeStockRenameService {

    private final ChargeInstrumentRepository chargeInstrumentRepository;
    private final UserChargeRepository userChargeRepository;
    private final ChargeInstrumentResolver chargeInstrumentResolver;

    /** A profile is unique on its code and start date, so one of two that start on the same day would be lost: refused. */
    @Transactional(readOnly = true)
    public void refuseClash(String stockCode, String toStockCode) {
        Set<LocalDate> starts = startDates(stockCode);
        starts.retainAll(startDates(toStockCode));
        if (!starts.isEmpty()) {
            throw StockMoveRefusal.ofDays(StockMoveRefusal.Reason.BOTH_HAVE_CHARGE_PROFILE, stockCode, toStockCode, starts,
                    stockCode + " cannot become " + toStockCode + ": both have a charge profile starting "
                    + starts + ", and one would be lost; remove one before renaming");
        }
    }

    /** How many charge profiles and recorded charges moved to the new code. */
    public record Renamed(int profiles, int charges) {
    }

    public Renamed rename(String stockCode, String toStockCode) {
        int profiles = chargeInstrumentRepository.renameStock(stockCode, toStockCode);
        int charges = userChargeRepository.renameStock(stockCode, toStockCode);
        chargeInstrumentResolver.evictAll();
        log.info("Renamed {} to {}: {} charge profiles, {} recorded charges", stockCode, toStockCode, profiles, charges);
        return new Renamed(profiles, charges);
    }

    private Set<LocalDate> startDates(String stockCode) {
        List<ChargeInstrumentEntity> profiles = chargeInstrumentRepository.findByStockCode(stockCode);
        return profiles.stream().map(ChargeInstrumentEntity::getStartDate).collect(Collectors.toSet());
    }
}
