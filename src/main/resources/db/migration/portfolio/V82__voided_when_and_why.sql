-- W-730 (D-1714): when a movement or a custody transfer was voided, and the reason its owner gave. One voided before has neither.
ALTER TABLE portfolio.security_movements
    ADD COLUMN voided_at   TIMESTAMP(6),
    ADD COLUMN void_reason TEXT;

ALTER TABLE portfolio.custody_transfers
    ADD COLUMN voided_at   TIMESTAMP(6),
    ADD COLUMN void_reason TEXT;
