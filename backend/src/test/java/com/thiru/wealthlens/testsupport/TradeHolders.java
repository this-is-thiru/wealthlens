package com.thiru.wealthlens.testsupport;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import org.mockito.quality.Strictness;

/** The trade selections and account holders unit tests read gains and lots for (W-485, W-502a). */
public final class TradeHolders {

    /** The holder id unit-test trades are stored under, standing for the login's own holder. */
    public static final String OWN_ID = "own-holder";

    /** What the profile naming the login's own holder takes: its {@code SELF} trades. */
    public static final TradeHolder PORTFOLIO_HOLDER = new TradeHolder(AccountType.SELF, OWN_ID);

    private TradeHolders() {
    }

    /** A register in which every request names the login's own holder, {@link #OWN_ID}, called "Self". */
    public static AccountHolders ownHolderOnly() {
        AccountHolderEntity own = new AccountHolderEntity();
        own.setId(OWN_ID);
        own.setName("Self");
        own.setOwn(true);
        AccountHolders holders = mock(AccountHolders.class, withSettings().strictness(Strictness.LENIENT));
        when(holders.resolve(any(), any())).thenReturn(own);
        when(holders.own(any())).thenReturn(own);
        return holders;
    }
}
