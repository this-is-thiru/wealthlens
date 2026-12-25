package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Registered reader for Zerodha tradebooks (W-540l1). */
@Component
public final class ZerodhaTradebookReader implements BrokerTradebookReader {

    @Override
    public BrokerName broker() {
        return BrokerName.ZERODHA;
    }

    @Override
    public boolean requiresFileExchange() {
        return false;
    }

    @Override
    public BrokerTradebook read(InputStream in, Optional<String> exchangeName, boolean allowEmpty) {
        return ZerodhaTradebook.read(in, allowEmpty);
    }
}
