-- W-586d: dated instrument facts, quoted on the unit basis in force on the observation date.
CREATE TABLE portfolio.instrument_valuations (
    id                    VARCHAR(255) PRIMARY KEY,
    stock_code            TEXT NOT NULL,
    valued_on             DATE NOT NULL,
    value_per_unit_rupees NUMERIC,
    basis                 TEXT NOT NULL,
    created_by            TEXT,
    updated_by            TEXT,
    created_at            TIMESTAMP(6),
    updated_at            TIMESTAMP(6),
    UNIQUE (stock_code, valued_on),
    CHECK ((basis IN ('QUOTED_HIGH', 'NAV') AND value_per_unit_rupees IS NOT NULL AND value_per_unit_rupees > 0)
        OR (basis = 'NOT_LISTED' AND value_per_unit_rupees IS NULL))
);
