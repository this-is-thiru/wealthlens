# The app under Render's free limits (W-970, 2027-01-01)

**Answer.** It runs and fits in memory, but does not wake fast enough on the free plan: 100 s at best against the 60 s aimed at. At 0.5 CPU, the smallest paid size, it wakes in 15 s with changed start settings.
Measured on GitHub's machines with made-up data, plan `plans/W-970.md`. Nothing was opened at Render or published.

## What was compared
| Version | What it is |
|---|---|
| A | the image as it is at master c471e856b |
| B | A with `-XX:+UseSerialGC -Xmx160m -Xss512k -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=64m` |
| C | B with `-Xms160m`, the jar unpacked, and a Java 25 start-up cache (`-XX:AOTCache`) made by a training start against an empty database |

## Results, 512 MB and no swap
| | A, 0.1 CPU | B, 0.1 CPU | C, 0.1 CPU | A, 0.5 CPU | B, 0.5 CPU | C, 0.5 CPU |
|---|---|---|---|---|---|---|
| Wake to first answer, s | 359 to 406 | 163 to 167 | 100 to 104 | 69 to 71 | 36 | 15 |
| First start on an empty database, s | 435 | 168 | 107 to 108 | 73 | 38 | 17 |
| Sign in, s | 11 to 16 | 4 to 6 | 6 | 2 | 2 | 1 |
| First tax computation, s | 7 to 10 | 6 to 7 | 4 to 6 | 2 | 1 | 1 |
| Upload a PDF (1 or 50 pages), s; limit 10 | 7 to 9 | 7 to 9 | 5 to 6 | 1 to 2 | 2 | 1 |
| Read a 50-page PDF, s; limit 30 | 14 | 11 to 12 | 9 to 10 | 4 | 3 | 1.5 |
| Peak memory, MB of 512 | 440 | 438 | 413 | 446 | 438 | 417 |
| Stopped for memory | never | never | never | never | never | never |

At 0.1 CPU, A, B and C woke four times each (C once more in the second run), one of them with the database held to 0.1 CPU too, which changed little. At 0.5 CPU each woke twice. Memory is what the container cannot give back,
so file cache is left out, and it includes the PDF reader's own process.

## Against the pass marks
| Mark | A | B | C |
|---|---|---|---|
| Never stopped for memory | yes | yes | yes |
| Both PDFs read without a time-out | yes, with 1 s to spare on upload | yes, with 1 s to spare | yes, with 4 s to spare |
| Wakes within 60 s at 0.1 CPU | no | no | no |

## What to know before relying on it
- The times are rough for Render: its 0.1 CPU is a different machine, and whether it lends more at a start was not found. The memory carries over better. Only a trial on Render settles the times.
- One person, one request at a time, an almost empty account. Many trades or two people at once were not measured, and 70 to 100 MB is what is left at the peak.
- The PDFs of the first run carried no form heading, so their reading ended as "failed" after the PDF was read; the log showed no failed reader. The second run's had the heading and were read: C at 0.1 CPU, all three at 0.5 CPU.
- C's cache ties the image to its settings: made with a heap of 160 MB and started where the first heap size was left to Java, the app did not start at all ("archived heap objects cannot be loaded"). With `-Xms` equal to `-Xmx` it started every
  time. The cache adds 167 MB to the image, and making it needs a database while the image is built.
- A free database ends 30 days after it is made and has no backups (render.com/docs/free.md, read 2027-01-01). The price of the paid size was not read.

## Recommendation
- A short trial to look at the app: the free plan with C, knowing that the first visit after 15 idle minutes waits well over a minute.
- Real use: the 0.5 CPU, 512 MB size with C, and a paid database.
- C is worth building whatever the host: placed as `W-971` in the hosting backlog.

Runs: [A and B at 0.1 CPU](https://github.com/this-is-thiru/wealthlens/actions/runs/53081661721), [C at 0.1 CPU](https://github.com/this-is-thiru/wealthlens/actions/runs/53083607990), [0.5 CPU, and C again with a readable
form](https://github.com/this-is-thiru/wealthlens/actions/runs/53086227896).
