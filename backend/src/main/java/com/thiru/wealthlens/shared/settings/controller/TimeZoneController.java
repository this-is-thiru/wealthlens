package com.thiru.wealthlens.shared.settings.controller;

import com.thiru.wealthlens.shared.config.TimeSettings;
import com.thiru.wealthlens.shared.settings.TimeZoneResponse;
import com.thiru.wealthlens.shared.web.PublicApi;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The zone to show times in, public so a front end can read it before anyone signs in (W-403, D-958 (3)). */
@PublicApi
@RestController
@RequiredArgsConstructor
public class TimeZoneController {

    private final TimeSettings time;

    @GetMapping("/time-zone")
    public TimeZoneResponse timeZone() {
        return new TimeZoneResponse(time.zone().getId());
    }
}
