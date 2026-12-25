package com.thiru.wealthlens.portfolio.instrument.dto;

import org.springframework.modulith.NamedInterface;

/**
 * A bond or debenture's facts as the owner registers them (W-437c, D-1088): facts, not a term — which of them make its gain
 * short-term or give it twelve months is the tax side's rule data (1961 s.2(42A), s.50AA; 2025 s.2(101), s.76), so a change in
 * the law is a change of data there.
 *
 * @param listed whether it is listed in a recognised stock exchange in India
 * @param marketLinked whether it is a market-linked debenture: a debt security whose returns are linked to market returns on other
 *         securities or indices, or one SEBI classifies or regulates as such
 */
@NamedInterface(name = "instruments", propagate = false)
public record BondFacts(boolean listed, boolean marketLinked) {
}
