/**
 * What a computation returns — the year-independent {@code TaxComputation}, its id and receipt, and the projection
 * that builds it. Internal to {@code taxengine}: {@code taxplanning} stores {@code api.ComputedTax}, so no other module
 * reads this package (W-389 (2)).
 */
package com.thiru.wealthlens.taxengine.result;
