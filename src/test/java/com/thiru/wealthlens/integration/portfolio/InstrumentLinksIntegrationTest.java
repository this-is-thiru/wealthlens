package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Every column that names a stock is linked to the instrument, or is listed here with why it is not (W-650i, D-1631): a new table without the
 * link would state again what the stock is, and a rename, which reads the links, would miss it.
 */
class InstrumentLinksIntegrationTest extends AbstractIntegrationTest {

    private static final String AN_EVENT = "a company event can be of a stock nobody here holds; the holder's lot is refused where its stock is not on file";
    private static final String AS_WRITTEN = "a trade not recorded yet, whose stock may not be on file";

    private static final Map<String, String> NOT_LINKED = Map.ofEntries(
            Map.entry("portfolio.instruments.stock_code", "the instrument itself"),
            Map.entry("portfolio.trade_outcomes.stock_code", "a property sold is kept under its own name; instrument_code, worked out from it, is linked"),
            Map.entry("portfolio.held_trades.stock_code", AS_WRITTEN),
            Map.entry("portfolio.pending_trades.stock_code", AS_WRITTEN),
            Map.entry("portfolio.holding_corrections.stock_code", "a log of what a rebuild changed, kept as it was"),
            Map.entry("brokercharges.charge_instruments.stock_code", "a shipped scheme, found by its ISIN; most are of funds nobody here holds"),
            Map.entry("brokercharges.user_charges.stock_code", "names its trade, which is linked"),
            Map.entry("corporate.corporate_action.stock_code", AN_EVENT),
            Map.entry("corporate.corporate_action.to_stock_code", AN_EVENT),
            Map.entry("corporate.corporate_action.main_stock_code", AN_EVENT),
            Map.entry("corporate.corporate_action_demerger_stocks.stock_code", AN_EVENT),
            Map.entry("corporate.corporate_action_legs.target_stock_code", AN_EVENT),
            Map.entry("corporate.applied_corporate_actions.stock_code", AN_EVENT),
            Map.entry("corporate.lastly_performed_corporate_action.stock_code", AN_EVENT),
            Map.entry("corporate.staged_corporate_actions.exchange_code", "the exchange's own code; the stock is worked out when read"));

    private static final String UNLINKED_COLUMNS = """
            SELECT n.nspname || '.' || t.relname || '.' || a.attname
            FROM pg_attribute a JOIN pg_class t ON t.oid = a.attrelid JOIN pg_namespace n ON n.oid = t.relnamespace
            WHERE t.relkind = 'r' AND a.attnum > 0 AND NOT a.attisdropped AND a.attname ~ '(stock|instrument|exchange)_code$'
              AND n.nspname NOT IN ('pg_catalog', 'information_schema')
              AND NOT EXISTS (SELECT 1 FROM pg_constraint c WHERE c.contype = 'f' AND c.confrelid = 'portfolio.instruments'::regclass
                  AND c.conrelid = t.oid AND a.attnum = ANY (c.conkey))""";

    @Test
    void columns_whenTheyNameAStock_areLinkedToTheInstrumentOrListedWithWhy() {
        // When
        List<String> unlinked = new JdbcTemplate(postgresDataSource).queryForList(UNLINKED_COLUMNS, String.class);

        // Then
        assertThat(unlinked).as("link the column to portfolio.instruments, or list it here with why not").containsExactlyInAnyOrderElementsOf(NOT_LINKED.keySet());
    }
}
