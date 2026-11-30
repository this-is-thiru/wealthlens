package com.thiru.wealthlens.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * The body of both registration and the password change (W-380 (4) splits it). Only the two fields both routes read are required here;
 * {@code newPassword} and {@code privacyNoticeVersion} each belong to one route.
 */
@Data
public class RegistrationRequest {
	@NotBlank
	private String email;
	@NotBlank
	private String password;
	private String newPassword;
	/** The version of the privacy notice the person read before consenting, from {@code GET /api/v1/public/privacy/rights} (W-250). */
	private String privacyNoticeVersion;
}
