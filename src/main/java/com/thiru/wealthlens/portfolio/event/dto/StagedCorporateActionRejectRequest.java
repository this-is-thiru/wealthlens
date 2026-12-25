package com.thiru.wealthlens.portfolio.event.dto;

/** Why a staged exchange corporate action is rejected (W-540q1); stored as its review note. */
public record StagedCorporateActionRejectRequest(String reviewNote) {
}
