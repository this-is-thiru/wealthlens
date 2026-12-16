package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Registered reader for Upstox tradebooks (W-540l1). */
@Component
public final class UpstoxTradebookReader implements BrokerTradebookReader {

    @Override
    public BrokerName broker() {
        return BrokerName.UPSTOX;
    }

    @Override
    public boolean requiresFileExchange() {
        return false;
    }

    @Override
    public List<BrokerTrade> read(InputStream in, Optional<String> exchangeName) {
        return UpstoxTradebook.read(in);
    }
}
