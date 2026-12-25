package com.thiru.wealthlens.identity.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A rotated pair (W-358b): the new access token, its lifetime in seconds, and the refresh token that replaces the one presented. */
public record RefreshResponse(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresInSeconds,
                              @JsonProperty("refresh_token") String refreshToken) {

    /** As the sign-in's {@code token_type}, spelt as every other field of both answers (W-380e). */
    @JsonProperty("token_type")
    public String tokenType() {
        return "Bearer";
    }
}
