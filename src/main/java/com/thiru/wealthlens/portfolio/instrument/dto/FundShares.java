package com.thiru.wealthlens.portfolio.instrument.dto;

import org.springframework.modulith.NamedInterface;

/**
 * A fund's holdings shares for one tax year, as its factsheet states them, in basis points (W-437a, D-1073): facts, not a
 * class — which of them make a unit equity-oriented or a Specified Mutual Fund's is the tax side's rule data (1961 s.112A
 * Explanation (a), s.50AA Explanation (ii); 2025 s.198(8), s.76(5)(b)), so a change in the law is a change of data there.
 *
 * @param listedEquityBasisPoints its total proceeds invested in equity shares of domestic companies listed on a recognised
 *         stock exchange, as the annual average of monthly averages of opening and closing figures
 * @param debtAndMoneyMarketBasisPoints its total proceeds invested in debt and money-market instruments, as the annual average
 *         of daily closing figures
 * @param exchangeTradedFundUnitsBasisPoints its total proceeds invested in units of one other fund traded on a recognised
 *         stock exchange; 0 for a fund that is not a fund of funds
 * @param exchangeTradedFundEquityBasisPoints that other fund's total proceeds in such listed equity shares; 0 when none
 * @param debtFundUnitsBasisPoints its total proceeds invested in units of funds investing more than 65% in debt and
 *         money-market instruments; 0 when none
 */
@NamedInterface(name = "instruments", propagate = false)
public record FundShares(int listedEquityBasisPoints, int debtAndMoneyMarketBasisPoints, int exchangeTradedFundUnitsBasisPoints,
        int exchangeTradedFundEquityBasisPoints, int debtFundUnitsBasisPoints) {

    /** One hundred per cent, in basis points. */
    public static final int WHOLE = 10_000;

    public FundShares {
        for (int share : new int[] {listedEquityBasisPoints, debtAndMoneyMarketBasisPoints, exchangeTradedFundUnitsBasisPoints,
                exchangeTradedFundEquityBasisPoints, debtFundUnitsBasisPoints}) {
            if (share < 0 || share > WHOLE) {
                throw new IllegalArgumentException("A fund's share is between 0 and 10000 basis points (100%), not " + share);
            }
        }
    }
}
