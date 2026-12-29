package com.thiru.wealthlens.tax.planning.jobs;

/**
 * A tax job the owner can ask for (W-852).
 *
 * @param name the job's name, as {@link TaxJob#name()}
 * @param canRun false for the Gazette watch while its own switch is off
 */
public record TaxJobListing(String name, boolean canRun) {
}
