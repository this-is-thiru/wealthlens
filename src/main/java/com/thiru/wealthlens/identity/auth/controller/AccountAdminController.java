package com.thiru.wealthlens.identity.auth.controller;

import com.thiru.wealthlens.identity.auth.dto.RegisteredAccount;
import com.thiru.wealthlens.identity.auth.service.RegisteredUserDirectory;
import com.thiru.wealthlens.shared.web.AdminApi;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Finds the person an admin's other routes name by their whole email (W-877). */
@RequiredArgsConstructor
@AdminApi
@RestController
public class AccountAdminController {

    private final RegisteredUserDirectory registeredUserDirectory;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/accounts")
    public PagedModel<RegisteredAccount> accounts(@RequestParam Optional<String> search, Pageable pageable) {
        return new PagedModel<>(registeredUserDirectory.accounts(search, pageable));
    }
}
