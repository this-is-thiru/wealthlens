/**
 * What a computation returns — the year-independent {@code TaxComputation}, its id and receipt, and the projection
 * that builds it. Internal to {@code tax.engine}: {@code tax.planning} stores {@code api.ComputedTax}, so no other module
 * reads this package (W-389 (2)).
 */
package com.thiru.wealthlens.tax.engine.result;
