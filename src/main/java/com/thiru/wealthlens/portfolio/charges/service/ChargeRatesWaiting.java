package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Rate cards to check again, and stored cards and fund profiles that differ from the shipped ones (W-808). */
@Component
@RequiredArgsConstructor
class ChargeRatesWaiting implements WaitingForAdmin {

    private final ChargeScheduleService chargeScheduleService;
    private final ChargeSeederService chargeSeederService;

    @Override
    public List<WaitingCount> waiting() {
        return List.of(
                new WaitingCount("UNVERIFIED_CHARGE_SCHEDULES", chargeScheduleService.findUnverified().size()),
                new WaitingCount("DIFFERING_CHARGE_SCHEDULES", chargeSeederService.findDrift().size()),
                new WaitingCount("DIFFERING_INSTRUMENT_PROFILES", chargeSeederService.findInstrumentDrift().size()));
    }
}
