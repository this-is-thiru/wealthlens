package com.thiru.wealthlens.brokercharges.controller;

import com.thiru.wealthlens.brokercharges.dto.response.ProfileGapReport;
import com.thiru.wealthlens.brokercharges.service.ProfileGapReview;
import com.thiru.wealthlens.shared.web.AdminApi;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Settles, across every user, the stored charges marked as gaps for want of a scheme profile (W-666): an admin's operation. */
@RequiredArgsConstructor
@AdminApi
@RestController
public class ProfileGapController {

    private final ProfileGapReview profileGapReview;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/user-charges/profile-gaps/review")
    public ProfileGapReport review() {
        return profileGapReview.review();
    }
}
