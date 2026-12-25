/**
 * What a person owns: trades, holdings, stock events, charges, and profit and loss.
 *
 * <p>{@code tax} sees only its named interfaces, each on the types themselves (W-693): {@code holdings}, what is held and by whom;
 * {@code instruments}, what a stock is; {@code gains}, what a year's sales came to. Each says {@code propagate = false}: without it
 * Modulith publishes every type a marked one refers to as well.
 */
@ApplicationModule(
    type = ApplicationModule.Type.CLOSED,
    allowedDependencies = {"shared", "identity :: erasure"}
)
package com.thiru.wealthlens.portfolio;

import org.springframework.modulith.ApplicationModule;
