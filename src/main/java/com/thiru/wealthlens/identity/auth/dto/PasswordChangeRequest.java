package com.thiru.wealthlens.identity.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * A signed-in caller's password change (W-380c): the current password and the new one. No email, since the token names the caller,
 * and the app refuses any other field.
 */
public record PasswordChangeRequest(@NotBlank String password, @NotBlank @AcceptablePassword String newPassword) {
}
