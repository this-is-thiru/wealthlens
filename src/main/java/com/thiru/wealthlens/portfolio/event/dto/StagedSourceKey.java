package com.thiru.wealthlens.portfolio.event.dto;

import java.time.LocalDate;

/** What makes an exchange's row the same row again, within one exchange (V59's unique index); {@code exDate} is null when blank. */
public record StagedSourceKey(String exchangeCode, LocalDate exDate, String rawPurpose) {
}
