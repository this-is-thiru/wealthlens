-- W-577: a buyback recorded before V58 has no disposal action on its outcome, so its tax was computed as an ordinary sale.
-- Its sale transaction names the buyback. Fills unset rows only, so a second run changes nothing.
UPDATE portfolio.trade_outcomes o
SET disposal_corporate_action = t.corporate_action
FROM portfolio.transactions t
WHERE o.disposal_corporate_action IS NULL
  AND t.id = o.source_sell_transaction_id
  AND t.email = o.email
  AND t.corporate_action = 'BUYBACK';
