package com.thiru.wealthlens.portfolio.instrument.repository;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * Every table whose rows name an instrument, read from the database's own links (W-650g, D-1631), so a table added with a link is moved by
 * a rename without anyone listing it: two tables had been missed.
 */
@Repository
@RequiredArgsConstructor
public class InstrumentLinks {

    private static final String LINKED_TABLES = """
            SELECT n.nspname || '.' || t.relname,
                   EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid = t.oid AND a.attname = 'stock_name' AND NOT a.attisdropped)
            FROM pg_constraint c JOIN pg_class t ON t.oid = c.conrelid JOIN pg_namespace n ON n.oid = t.relnamespace
            WHERE c.contype = 'f' AND c.confrelid = 'portfolio.instruments'::regclass ORDER BY 1""";

    private final EntityManager entityManager;

    /** Moves every row naming the one code to the other, which is on file, and its name with it; how many moved, by table. */
    public Map<String, Integer> move(String stockCode, String toStockCode, String toStockName) {
        entityManager.flush();
        Map<String, Integer> moved = new TreeMap<>();
        List<Object[]> tables = entityManager.createNativeQuery(LINKED_TABLES, Object[].class).getResultList();
        for (Object[] table : tables) {
            boolean isNamed = (Boolean) table[1];
            var update = entityManager.createNativeQuery("UPDATE " + table[0] + " SET stock_code = :to" + (isNamed ? ", stock_name = :name" : "")
                    + " WHERE stock_code = :from").setParameter("to", toStockCode).setParameter("from", stockCode);
            if (isNamed) {
                update.setParameter("name", toStockName);
            }
            moved.put((String) table[0], update.executeUpdate());
        }
        entityManager.clear();
        return moved;
    }
}
