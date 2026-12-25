package com.thiru.wealthlens.identity.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** What a person sends to register; the password change has its own body, {@link PasswordChangeRequest} (W-380c). */
@Data
public class RegistrationRequest {
	@NotBlank
	private String email;
	@NotBlank
	@AcceptablePassword
	private String password;
	/** The version of the privacy notice the person read before consenting, from {@code GET /api/v1/public/privacy/rights} (W-250). */
	private String privacyNoticeVersion;
}
