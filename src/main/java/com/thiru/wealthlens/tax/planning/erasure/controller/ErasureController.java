package com.thiru.wealthlens.tax.planning.erasure.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.erasure.ErasureReceipt;
import com.thiru.wealthlens.tax.planning.erasure.ErasureService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A user's request to erase one of their profiles (W-235 C3a). Accepted, not done: the erasure follows the hold the receipt names.
 * A {@code /me} route: the user is the token's ({@code @CallerEmail}), never the path's (W-358c1). Once asked, nothing of the profile can be read, so
 * the copy comes first: {@code GET …/profiles/{profileId}/computations} lists its receipts and {@code GET
 * …/computations/{receipt}/report} gives each one's PDF (D-477 C1a, W-123b).
 */
@RequiredArgsConstructor
@MeApi
@RestController
public class ErasureController {

    private final ErasureService service;

    @PostMapping("/profiles/{profileId}/erasure")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ErasureReceipt request(@CallerEmail String email, @PathVariable String profileId) {
        return service.request(email, profileId);
    }

    /** The receipts of the caller's requests, latest first, to read again after the page is gone (W-756). */
    @GetMapping("/profile-erasures")
    public List<ErasureReceipt> receipts(@CallerEmail String email) {
        return service.receipts(email);
    }
}
