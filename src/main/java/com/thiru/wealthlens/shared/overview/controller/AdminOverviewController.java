package com.thiru.wealthlens.shared.overview.controller;

import com.thiru.wealthlens.shared.overview.AdminOverview;
import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import com.thiru.wealthlens.shared.web.AdminApi;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** What waits for an admin, in one call (W-808). */
@AdminApi
@RestController
@RequiredArgsConstructor
public class AdminOverviewController {

    private final List<WaitingForAdmin> parts;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_USER')")
    public AdminOverview overview() {
        return new AdminOverview(parts.stream().flatMap(part -> part.waiting().stream())
                .sorted(Comparator.comparing(WaitingCount::name)).toList());
    }
}
