-- W-385c (D-1096): a trade's idempotency key is unique per user, as every lookup and held_trades' index are (V17).
-- Unique on the key alone met another user's row, so a key two users chose alike failed the second user's trade (500).
-- Every stored row already satisfies the new index: unique on the key alone is stricter.
DROP INDEX transaction_idempotency_key_idx;
CREATE UNIQUE INDEX transaction_idempotency_key_idx ON transactions (email, idempotency_key) WHERE idempotency_key IS NOT NULL;
