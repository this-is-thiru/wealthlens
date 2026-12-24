-- W-650e (D-1631): a staged row keeps what its exchange calls the stock (NSE's symbol, BSE's number); which stock on file that is, is
-- read from the instruments' identifiers when the row is shown. A BSE row that took the stock's code instead of its number is put right
-- after the start, from the numbers BSE's own list confirms (runbook 1.90).
ALTER TABLE corporate.staged_corporate_actions RENAME COLUMN stock_code TO exchange_code;
