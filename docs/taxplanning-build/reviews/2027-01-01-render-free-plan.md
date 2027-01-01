# The app under Render's free limits (W-970, 2027-01-01)

**Answer.** It runs on the free plan for a first test with two or three people, if the image is changed (version E below) and something calls the app every ten minutes or so, so that it never sleeps. Without that call the first visit waits 66 to 68 s,
against 359 to 406 s for today's image. The owner chose the free plan only (2027-01-01).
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
| Peak memory, MB of 512 | 440 | 437 | 413 | 446 | 438 | 417 |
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

## Faster starts, and three people at once (0.1 CPU, 512 MB)
| Version | What it adds |
|---|---|
| D | C, its cache made by a fuller training run: three people sign in, compute and upload |
| E | D, with Spring's setup prepared while the image is built (`process-aot`, `-Dspring.aot.enabled=true`) |
| F | E, with each part loaded at its first use (`spring.main.lazy-initialization`) |

| | C | D | E | F |
|---|---|---|---|---|
| Wake to first answer, s | 100 to 104 | 122 to 127 | 66 to 68 | 58 to 62 |
| Sign in, s | 6 | 6 | 4 to 5 | 5 |
| First tax computation, s | 4 to 6 | 3 | 2 to 3 | 23 to 26 |
| Peak memory, one person, MB | 413 | 412 | 402 | 394 |
| Three at once, first turn: sign in, s | not run | 16 | 12 | 11 |
| Three at once, first turn: tax computation, s | not run | 7 | 4 to 5 | 26 |
| Three at once, second turn: sign in, s | not run | 5 to 6 | 4 to 6 | 3 |
| Three at once, second turn: tax computation, s | not run | 2 to 4 | 1 to 2 | 1 to 2 |
| Three PDFs uploaded in the same seconds | not run | all refused | all refused | all refused |
| Peak memory, three at once, MB | not run | 460 | 470 | 452 |

- E is the one to use. F meets 60 s in two of three wakes and in the run with three people, but the first tax computation then waits about 25 s: the wait is moved, not removed.
- Three uploads at the same moment were all refused, "The PDF reader took longer than PT10S"; one at a time works (5 to 6 s). Uploading documents is off unless `app.tax.documents.enabled` is set, and can stay off for the test.
- At 470 MB, 42 MB are left. Three readers at once is the most that was tried.
- Spring's build-time setup fixes the profile and the switched parts when the image is built, and building needs a database. Only the calls above were run on it, not the test suite.

## Can it use less memory
Tried because the owner asked about other base images and optimisations. E, H and J ran one after another on one machine; G and I each on their own.

| | E: Alpine | H: E on Debian | J: Debian, leaner settings | G: E, tightest settings | I: IBM Semeru runtime |
|---|---|---|---|---|---|
| Wake, s | 59 to 69 | 60 to 66 | 64 to 69 | 69 to 73 | did not start in 20 min |
| Peak, one person, MB | 402 | 403 | 393 | 358 | |
| Peak, three at once, MB | 464 | 464 | 460 | 403 | |
| Three sign in at once | yes | yes | yes | one of three failed, out of memory | |
| Image size on disk | 1.01 GB | 1.17 GB | not noted | 1.02 GB | |

J: heap 144 MB, compact object headers, 10 request threads, one C memory pool. G: heap 112 MB, compact object headers, 256 KB thread stacks, 40 MB for compiled code, 10 request threads. I: a 200 MB class cache, opened read-only; why it
stopped while starting was not looked into.

- The base image does not change the memory: what Java holds is the same on both. Of E's 375 MB reserved as in use by Java itself, the heap is 160 MB, the start-up cache 165 MB and compiled code 24 MB; the rest is about 26 MB.
- Stay with E. J saves about 2 %, within what runs differ by; G saves 11 % and refuses a sign-in when three come at once.
- A first run had Debian waking in 45 to 48 s against 66 to 69 s. Side by side the gain was gone: that machine was faster. Times taken on different machines, the tables above included, can differ by about a third for that reason alone.
- What would cut much more is a native image, which was not tried and needs the PDF reader rebuilt.

## Never sleeping
Render's own article says a free service that gets a call at least every 15 minutes never sleeps, and that one service awake all month uses up to 744 of the 750 free hours; a second free service would go past them
(render.com/articles/do-render-apps-sleep-or-have-cold-starts.md, read 2027-01-01). Render may still restart a free service, and then the wait is E's.

## Recommendation
- For the test with two or three people: the free plan, version E (`W-971`), and a call to `GET /api/v1/public/settings/time-zone` every ten minutes from a free monitoring service, which the owner sets up.
- Keep document upload off, or ask people to upload one at a time.
- Before giving anyone the address: close open registration. Made-up or test data only, since the free database ends after 30 days and has no backups.

Runs: [A and B at 0.1 CPU](https://github.com/this-is-thiru/wealthlens/actions/runs/53081661721), [C at 0.1 CPU](https://github.com/this-is-thiru/wealthlens/actions/runs/53083607990), [0.5 CPU, and C again with a readable
form](https://github.com/this-is-thiru/wealthlens/actions/runs/53086227896), [D, E, F and three
people at once](https://github.com/this-is-thiru/wealthlens/actions/runs/53088806387), [E, G, H and I](https://github.com/this-is-thiru/wealthlens/actions/runs/53091627269), [E, H and J on
one machine](https://github.com/this-is-thiru/wealthlens/actions/runs/53093784066).
