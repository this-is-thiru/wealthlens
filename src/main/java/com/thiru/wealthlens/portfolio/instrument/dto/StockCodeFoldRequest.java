package com.thiru.wealthlens.portfolio.instrument.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * The code a stock code's rows move to, and the name they carry there (W-532): one instrument entered under two codes becomes
 * one, without a corporate action, since nothing happened to the instrument.
 */
public record StockCodeFoldRequest(@NotBlank String toStockCode, @NotBlank String toStockName) {
}
