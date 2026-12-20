# Batch 9 — hand-off to Codex (W-586e part e3b; 2026-12-20)

Claude plans and reviews; Codex builds. Build **only** `plans/W-586e.md` § "Part e3b — the import start moves earlier"
(D-1456, C1 – C5 as recommended). Not approved, do not build: W-582, W-586e e4, W-598 – W-602.

**Before you start:** `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json` and Claude's uncommitted docs. Read the
e3b section, D-1456 and, for the check C4 extends, D-1450 – D-1455. Run Maven with your writable `-Dmaven.repo.local` under
/private/tmp.

**First, before code:** list every place the import start is read or written and every write the import makes before its first
family (credits, coverage, held rows), and name which C3 transaction carries the move for each case. Stop and report only if one
fits none of C3's three cases.

**Inventory accepted (Clarification 1, 2026-12-20):** your list stands; build from it. The login's own holder, created by
`AccountHolders.resolve` on first use, is an identity record outside C3: it does not depend on the start, every route creates it
the same way, and a repeat writes nothing. Leave it as it is.

**Points to hold to**
- C1's hand-entry test is per broker and holder, not per stock: a non-voided transaction of any status that
  `HeldTradeService.isImported` doesn't mark, a non-voided movement other than `OPENING_POSITION`, or a non-voided incoming
  custody transfer (D-1458), dated before the current start.
- C2/C3: the start only moves earlier, by a conditional update, in the first committed write; a refused file leaves it as it was.
  **Locking is Revision 2 (D-1458), which replaces Revision 1 (D-1457):** no change to `HoldingKeyLock`. The start move's
  transaction begins with `LOCK TABLE portfolio.transactions, portfolio.security_movements, portfolio.custody_transfers IN SHARE
  ROW EXCLUSIVE MODE`, before any key lock, then re-checks C1 and runs the conditional update. Add Revision 2's three tests and
  its bite.
- C4 changes e3a for `HOLDINGS_STATEMENT` openings only: rows on or before T are held, the derived quantity includes T's
  trades, coverage must reach T. Hand openings keep `isBefore`. The runbook's §1.65 is already amended; do not edit the runbook.
- No migration.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run only the classes you add or change, the unit tests that name a class you changed, `OpeningBackfillIntegrationTest`,
  `BrokerImportIntegrationTest`, `HoldingsOpeningIntegrationTest` and `./mvnw validate`. No full tier and no `-Pbenchmark`.
- Run the plan's three bites and revert each byte for byte.
- Do not commit. Report "W-586e e3b built" with the files changed, test output, bite results and any test-only fixes.
