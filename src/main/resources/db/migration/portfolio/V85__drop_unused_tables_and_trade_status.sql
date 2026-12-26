-- V48 moved unrecorded trades to pending_trades. A leftover would now be read as recorded.
DO $$
DECLARE
    unrecorded BIGINT;
BEGIN
    SELECT count(*) INTO unrecorded FROM portfolio.transactions
    WHERE status IS NOT NULL AND status <> 'PROCESSED';
    IF unrecorded > 0 THEN
        RAISE EXCEPTION 'Cannot drop portfolio.transactions.status: % unrecorded trades', unrecorded;
    END IF;
END $$;

DROP TABLE portfolio.held_trades;
DROP TABLE portfolio.lastly_performed_corporate_action;
ALTER TABLE portfolio.transactions DROP COLUMN status;
