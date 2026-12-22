# Buyback order fees (W-212, 2026-12-22)

Each broker's own page, fetched raw with curl on 2026-12-22 (D-396).

| Broker | Page | sha256 | What it says | Status |
|---|---|---|---|---|
| Zerodha | zerodha.com/charges | `b3ef2426faf0f2e0…` | "Corporate action order charges": "₹20 plus GST will be charged for OFS / buyback / takeover / delisting orders placed through Console." | READ |
| Upstox | upstox.com/brokerage-charges | `d00057d145503f63…` | "Buyback / Takeover / Delisting Charges": "₹20 + GST" | READ |
| Fyers | fyers.in/charges-list | `29b2a3c341c4369a…` | "OFS / Buyback": "₹ 20 per executed order or 0.3% per executed order (whichever is lower)" | READ |

- **No page dates its fee.** It is on every delivery card from 2025-04-01, as the undated brokerage rates are (W-177; D-1533).
- **Zerodha's help page** (support.zerodha.com, "buyback", sha256 `efd2cd54553ba4a0…`): "₹20 + 18% GST per order", not refunded if the order is refused, and
  statutory charges "are also applicable".
- **Securities transaction tax:** an issuer's letter of offer says 0.1 % applies to a tender, as it settles through the exchange
  (`2026-12-11-tender-events.md`; the issuer's statement, not law). The app charges it, as on any sale.
- **Not found:** whether the depository charge applies to a tendered share. It is charged as on any sale, as before.
