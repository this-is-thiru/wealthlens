/**
 * Everything the engine may read about a person and a year. {@code tax.planning} builds
 * {@code EngineInputs} from stored state and hands it in; this is why the package is a named
 * interface (decision D-048).
 */
@NamedInterface("input")
package com.thiru.wealthlens.tax.engine.input;

import org.springframework.modulith.NamedInterface;
