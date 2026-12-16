# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-571 DONE (D-1399) — PostgreSQL untyped null exDate fix in StagedCorporateActionRepository.existsSource; W-540l1 verified locally awaiting commit.
Stage           : W-571 committed and pushed; W-540l1 verified (validate/test-compile clean, 53/53 unit batch), pending coordinator commit next.
Last item commit: "corporate W-571: replace untyped null existsSource query with derived methods — D-1399"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1400. Next W-id: W-572. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V59.
Files touched   : backend/src/main/java/com/thiru/wealthlens/portfolio/service/BrokerTradebookImport.java, backend/src/main/java/com/thiru/wealthlens/portfolio/service/parser/BrokerTradebookReader.java, backend/src/main/java/com/thiru/wealthlens/portfolio/service/parser/BrokerTradebookRegistry.java, backend/src/main/java/com/thiru/wealthlens/portfolio/service/parser/ZerodhaTradebookReader.java, backend/src/main/java/com/thiru/wealthlens/portfolio/service/parser/UpstoxTradebookReader.java, backend/src/main/java/com/thiru/wealthlens/portfolio/service/parser/FyersTradebookReader.java, backend/src/test/java/com/thiru/wealthlens/portfolio/service/parser/BrokerTradebookRegistryTest.java, docs/taxplanning-build/plans/W-540l1.md, docs/taxplanning-build/BACKLOG.md. Untracked: AGENTS.md, .DS_Store.
Next step       : Commit W-540l1 separately (D-1400), push to PR #126, verify CI green (integration tier), then release/deploy m1.33 (V58 + V59 + §1.55).
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches; PostgreSQL rejects untyped `(:param IS NULL AND col IS NULL)` in JPQL for LocalDate (Spring Data derived `existsBy…ExDateIsNull…` avoids it).
Flags for owner : W-571 integration tier (StagedCorporateActionImportIntegrationTest 8/8) and W-540l1 BrokerImportIntegrationTest verify on PR #126 CI after push. W-540l2 waits on Zerodha sample; W-567 after m1.33 deploy; W-525/W-526 wait on S3.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
