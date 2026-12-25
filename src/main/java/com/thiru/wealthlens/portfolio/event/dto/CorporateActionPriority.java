package com.thiru.wealthlens.portfolio.event.dto;

/** A corporate action's new priority alone (W-358c3a: was a path segment); a correction of the whole action is a {@code PUT} (W-655). */
public record CorporateActionPriority(int priority) {
}
