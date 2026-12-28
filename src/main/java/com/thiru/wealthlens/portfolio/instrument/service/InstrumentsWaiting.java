package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/** Instruments still to be confirmed, as the admin list counts them (W-808). */
@Component
@RequiredArgsConstructor
class InstrumentsWaiting implements WaitingForAdmin {

    private final InstrumentService instrumentService;

    @Override
    public List<WaitingCount> waiting() {
        return List.of(new WaitingCount("UNCONFIRMED_INSTRUMENTS",
                instrumentService.instruments(Optional.empty(), List.of(), true, PageRequest.of(0, 1)).getTotalElements()));
    }
}
