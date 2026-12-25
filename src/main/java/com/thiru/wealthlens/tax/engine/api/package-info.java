/**
 * The way another module reaches the engine (W-103, D-442): {@code TaxCalculator} runs it, {@code TaxLaw} reads the year's law
 * and words, {@code TaxOptimiser} prices a change (W-389d); inputs in, figures out; pipeline and registry stay inside.
 */
@NamedInterface("api")
package com.thiru.wealthlens.tax.engine.api;

import org.springframework.modulith.NamedInterface;
