# WealthLens docs — index

Start here. Every kept doc is listed with what it is for. Anything removed is in a git tag: **`docs-history-m1`** (W-357a), **`docs-history-m2`** (the old deploy runbook, W-430), **`docs-history-m3`** (finished plans, reviews and work-item rows, W-432), **`docs-history-m4`** (the old README, `taxplanning-context/`, the design `PROGRESS.md`, W-434), **`docs-history-m5`** (the status board, work items, parked register and runbook extras, W-435) or **`docs-history-m6`** (plans finished since, and the hand-off files, W-675):
`git show docs-history-m1:<path>` prints a removed file, `git ls-tree -r --name-only docs-history-m1 docs/` lists them.

## Working on the build (`docs/taxplanning-build/`)

| Doc | What it is |
|---|---|
| [`00-START-HERE.md`](taxplanning-build/00-START-HERE.md) | the process: how an item is planned, built, verified and closed |
| [`CHECKPOINT.md`](taxplanning-build/CHECKPOINT.md) | where the work stands now — read first when resuming |
| [`DECISIONS.md`](taxplanning-build/DECISIONS.md) | every decision (D-001 …) and blocker (B-001 – B-004); the code cites these rows |
| [`BACKLOG.md`](taxplanning-build/BACKLOG.md) | every open item with its status, phase and, if parked, its gate; an item not in it is finished (W-435). The old board, work items and parked register are in tag `docs-history-m5` |
| [`ui-changes-W-650.md`](taxplanning-build/ui-changes-W-650.md) | the routes and fields W-650 changes, for the front end's session; delete once the UI is released with it |
| [`plans/`](taxplanning-build/plans/) | plans of items not yet finished (and two the rule packs cite) |
| [`01-PRD.md`](taxplanning-build/01-PRD.md), [`02-TECH-SPEC.md`](taxplanning-build/02-TECH-SPEC.md) | product requirements and the tax-planning technical spec |
| [`04-PROMPTS.md`](taxplanning-build/04-PROMPTS.md) | the session prompts |
| [`post-deployment-runbook.md`](taxplanning-build/post-deployment-runbook.md) | the deploy runbook for every module (also YouTrack WL-A-2); its run log starts fresh after W-334 |
| [`sources/`](taxplanning-build/sources/) | the Gazette and official sources every legal figure is taken from (cited by the rule packs) |
| [`reviews/`](taxplanning-build/reviews/) | the pack review `PackReviewTest` checks, the law-in-code audit CLAUDE.md §4 refers to, and the W-092 cell table the ITR forms cite; the rest in tag `docs-history-m3` |
| [`tools/`](taxplanning-build/tools/) | scripts: rule-pack relock, Act parsers, the WL-A-2 publisher |

## Design

| Doc | What it is |
|---|---|
| [`taxplanning-design/`](taxplanning-design/) | the tax design — the cited source for figures and structure (rule R1); `00-BRIEF.md` first. Written before the build: where it differs from the code, the code and `docs/modules/` are current (W-434) |

## Modules (`docs/modules/`)

One current doc per module, written from the code and citing it (W-357b, D-901; the template is `plans/W-357b.md` (tag `docs-history-m3`) C2a). Written so far:

| Module | Doc |
|---|---|
| `portfolio.calculator` — loan, SIP and chit calculators | [`modules/calculator.md`](modules/calculator.md) |
| `portfolio.template` — the upload template | [`modules/template.md`](modules/template.md) |
| `identity.auth` — accounts, sign-in, tokens | [`modules/auth.md`](modules/auth.md) |
| `portfolio.event` — corporate actions, recorded then applied per user and broker | [`modules/event.md`](modules/event.md) |
| `portfolio.charges` — rate cards, the charge engine, what each trade cost | [`modules/charges.md`](modules/charges.md) |
| `portfolio` — trades, holdings, outcomes and reports | [`modules/portfolio.md`](modules/portfolio.md) |
| `identity.privacy` — consent, grievances, breach notices, erasure | [`modules/privacy.md`](modules/privacy.md) |
| `shared` — what every module stands on | [`modules/shared.md`](modules/shared.md) |
| `tax.engine` — income tax as data, and the engine | [`modules/taxengine.md`](modules/taxengine.md) |
| `tax.planning` — profiles, drafts, computations, documents and tax operations (boundary, profiles, workspaces, drafts, salary import, assembly, portfolio bridge, computation, advisory views, report, documents and isolation, protection, erasure, jobs and the Gazette watch) | [`modules/taxplanning.md`](modules/taxplanning.md) |

Every module has its doc (W-357b complete).

`charges-engine/` and `trade-ledger/`, the charge engine's and the trade ledger's design notes, were deleted by W-357b6b (D-909) and
W-357b7c (D-913): what the code shows is in `modules/charges.md` and `modules/portfolio.md`, each of which also says what the
design names the code cites mean (§10). Plans, reviews and D-rows that cite either folder read it at tag `docs-history-m1`:
`git show docs-history-m1:docs/charges-engine/<file>` (or `…/trade-ledger/<file>`).
