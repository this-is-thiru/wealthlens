# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-745 to W-749 released with m1.98 (PR #218, D-1725 to D-1729, `plans/W-745.md`); W-750 released with m1.99 (D-1730); W-751 released with m1.100 (D-1731); W-752 to W-756 released with m1.101 (D-1732 to D-1736, plans/W-752.md); W-757 to W-759, W-830 and W-831 released with m1.102 (D-1737 to D-1739, plans/W-757.md); W-832 to W-836 released with m1.103 (D-1800 to D-1802, plans/W-832.md); W-837 to W-841 released with m1.104 (#231, D-1803 to D-1805, plans/W-837.md); W-842 to W-846 released with m1.104 (#233, #235, D-1806 to D-1808, plans/W-842.md); W-847 to W-849, W-870 and W-871 released with m1.107 (#239, D-1809 to D-1813, plans/W-847.md, no migration); W-872 to W-876 released with m1.108 (#241, D-1814 to D-1818, plans/W-872.md, no migration); W-877 to W-881 released with m1.110 (#243, D-1819, D-1840 to D-1843, plans/W-877.md, no migration). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-781 merged (#215 to #217; D-1749, plans/W-778.md); W-782 to W-786 merged (#219, D-1750, V84, plans/W-782.md); W-787 to W-790 merged (#220, D-1751, plans/W-787.md); W-791 to W-799 released with m1.100 (#222 and #223, D-1752, D-1753, V85, plans/W-791.md, plans/W-796.md); W-801 to W-803 merged (#225, D-1754, plans/W-801.md); W-804 to W-807 merged (#226, D-1755, V86, plans/W-804.md, limits B-005 and B-006); W-808 to W-812 released with m1.104 (#230, D-1756 to D-1758, plans/W-808.md, no migration); W-813 to W-817 released with m1.104 (#232, D-1760 to D-1762, plans/W-813.md, no migration); W-818 to W-822 released with m1.104 (#234, D-1763 to D-1766, plans/W-818.md, no migration); W-823 to W-827 released with m1.104 (#236, D-1767 to D-1769, plans/W-823.md, no migration); W-828 and W-829 released with m1.104 (#237, D-1759, plans/W-828.md, no migration); W-850 to W-854 released with m1.105 (#238, D-1820 to D-1824, plans/W-850.md, no migration); W-855 to W-858 released with m1.106 (#240, D-1825 to D-1828, plans/W-855.md, no migration); W-859 to W-863 released with m1.109 (#242, D-1829 to D-1833, plans/W-859.md, no migration); W-864 to W-868 built (D-1834 to D-1838, plans/W-864.md, no migration).
Stage           : The next release, both sessions, is the table in runbook §1. m1.110 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "tax, portfolio W-864 to W-868: say why a tax entry was refused and read each sheet value under its own heading — the reason was dropped, and an empty heading shifted the row (D-1834 to D-1838)"
Branch / PR     : B: m1.75. A: m1.125.
Current position: m1.110 (3f78cb10b) released, at Flyway V86; it is marked as released, having no SQL and no migration. The last build started was m1.104 (247ee6315) on dev, m1.103 on staging and prod. Static data last compared after m1.103: the same on each (runbook §1.92). Session A has W-869, D-1839 (a new range is to be agreed with B), runbook §1.98 on, Flyway V87 on; B has its own ranges (W-882 – W-889, D-1844 – D-1849, runbook §1.85 – §1.89).
Files touched   : none.
Next step       : B: propose the next batch. A: propose the next batch; W-800 (what the new design makes unused) waits until the new front end is live. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : WL-A-2 runbook copy awaits explicit publication approval (automatic review). Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --no-merges -E --grep='^[a-z]+(, [a-z]+)* W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # must be your session's branch in "Branch / PR"
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
