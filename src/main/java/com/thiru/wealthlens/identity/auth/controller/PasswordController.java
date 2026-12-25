package com.thiru.wealthlens.identity.auth.controller;

import com.thiru.wealthlens.identity.auth.dto.PasswordChangeRequest;
import com.thiru.wealthlens.identity.auth.service.AuthService;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A signed-in caller's password (split from {@code AuthController} by D-855 C6a, so each class has one zone). */
@RequiredArgsConstructor
@MeApi
@RestController
public class PasswordController {

    private final AuthService authService;

    /** No content, as logout: success is the status, and the answer names no one (W-380e). */
    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@CallerEmail String email, @Valid @RequestBody PasswordChangeRequest request) {
        authService.changePassword(email, request);
    }
}
