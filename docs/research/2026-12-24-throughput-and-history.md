# How fast the indexer works, and what going back to all years would take

State of https://garrulus.app on 2026-12-24, about 13:45 UTC, read from its public and admin GET endpoints; counts of the
literature from the OpenAlex API the same day. "Estimate" marks figures that were calculated, not measured.

## Short answers

- **What is still running:** the content of 1.32 million works and the identifier lookups of 244,000. At the pace of that
  day each needs about 10 more days.
- **What held it back:** the task queue, not the machine. One claim took about 0.25 s and gave out one or two tasks, and claims
  run one after another. More workers or a second machine would have changed nothing.
- **After the queue fix** (migration V38, ADR-0012 amendment): 2 to 4 days for the content backlog and hours for the lookups
  (estimate).
- **Going back to the first year:** about 3.8 million works before 2010, and about as many from 2010 on that are missing today.
  7.6 million in all, against 2.85 million works held now.

## What has run

| Job | Result |
|---|---|
| OpenAlex snapshot, 2010 to 2026 (run 3) | 464.8 million records read, 1.97 million kept, 1.70 million works created |
| Finder rollouts of 29 Nov, 6 Dec and 16 Dec | each read all indexed works again |
| Works indexed | 1,498,795: 337,597 with full text, 957,628 with an abstract, 203,414 with a title only |
| Works waiting for their content | 1,319,966 |
| Journals | 4,671 followed, 6,772 candidates |

## The queue

| Task type | Due | Done in 24 h | Time left at that pace |
|---|---|---|---|
| `RESOLVE_CONTENT` | 1,320,000 | 131,000 | 10 days |
| `LINK_WORK` | 244,000 | 24,000 | 10 days |
| `MATCH_NAMES` | 31,000 | 104,000 | waits for CLB, see below |

The name matching of api.checklistbank.org has answered 503 since 23 December 07:42 UTC. Works whose names were all matched before
are still indexed. A work with a name that is new to Garrulus waits, so papers with new species are the ones held up: 30,300 works at
13:45 UTC, 32,300 at 16:15 UTC. They go on by themselves when the service is back.

What limits it once claims are fast, in this order:

1. The cap of `RESOLVE_CONTENT` (`GARRULUS_INDEXER_TYPE_LIMITS`, default 10 at a time). A task took 1 to 2 s on average, so 10
   at a time give at most 400,000 to 700,000 works a day (estimate). Most of that time is waiting for other servers, so the cap
   and the number of workers can go up.
2. The spacing per publisher. It is deliberate and stays; the turns between publishers keep the other workers busy.
3. The PDF caps (5,000 a day for the history). About 64,000 PDFs took 168 GB so far, 2.6 MB each.
4. Name finding is not on this list. A task takes about 0.3 s including its claim, and only a few hundred wait.

## Going back to the first year

OpenAlex, articles and reviews of the 4,399 followed journals that have an OpenAlex id:

| Years | Works | With abstract | Open access |
|---|---|---|---|
| 1800 to 1899 | 84,092 | 16,838 | 64,652 |
| 1900 to 1949 | 310,524 | 72,718 | 123,297 |
| 1950 to 1979 | 766,294 | 335,522 | 202,557 |
| 1980 to 1999 | 1,357,500 | 761,265 | 425,308 |
| 2000 to 2009 | 1,264,270 | 845,486 | 520,171 |
| 2010 to 2026 | 5,827,242 | 4,845,331 | 4,378,810 |

**The history is not complete from 2010 on either.** The snapshot run covered the journals followed at that time. Those followed
later have only what the daily harvest and their own routes brought:

| Followed | Journals | Works 2010 to 2026 in OpenAlex |
|---|---|---|
| until 2 Dec | 1,856 | 1,980,201 (the run kept 1,969,238) |
| 9 Dec | 671 | 2,684,362 |
| 15 and 16 Dec | 1,113 | 559,829 |
| 22 Dec | 755 | 600,884 |

In a sample of 32 of the later journals, PNAS had 524 indexed works from 2010 to 2025 against 61,023 in OpenAlex, and 16 had
none. The site itself says that it covers works from 2000 on (`garrulus.first-year`), while the history starts in 2010.

What a run over all years would mean:

- **Import:** the snapshot is read once more, whatever the years. Works that exist are not changed. One run with a low
  `fromYear` such as 1500 (not 0 or blank) and `toYear` 2026 closes both gaps. `GARRULUS_FIRST_YEAR` has to go down first,
  on both apps, or the harvests skip the older works.
- **Time:** about 7.6 million works. At the pace of 24 December 58 days; at 400,000 to 700,000 a day 11 to 19 days (estimate).
- **Value:** before 1950 only one work in four has an abstract. Most of the rest is a title, or a scan whose text recognition
  is poor. 1980 to 2009 is the richest part: 2.6 million works, 1.6 million of them with an abstract.
- **Big general journals:** the 671 journals followed on 9 December hold 2.7 million works since 2010, PNAS alone 61,000. Most of
  those papers name no species that matters here. A filter by topic for journals of level `BROAD` would save much of the time.
- **Space:** the search index grows from 1.3 GB to about 8 GB per copy (estimate). The PDFs decide the rest: see "Storage
  forecast" below.
- **Other routes:** a journal's own routes and the Crossref history run once per journal. `ROUTE_BACKFILL` needs `"force": true`
  for a journal that had it, and Crossref is asked year by year, so a start in 1500 costs hundreds of empty requests per journal.
  For ZOBODAT, check first whether the agreement covers the older volumes.

### The plan (Markus, 2026-12-24)

First everything since 2000, then as far back as possible.

1. **Deploy the queue fix** (V38). Without it the works of step 2 alone take about 39 days.
2. **Complete since 2000:** one import, `{"type":"BACKFILL","payload":{},"priority":"BACKFILL","dedupKey":"backfill:since-2000"}`. It
   starts at `garrulus.first-year` (2000) and runs to this year, so no setting changes. It brings the 1.26 million works of
   2000 to 2009 and the 3.85 million that later journals lack since 2010, about 5.1 million: 7 to 13 days at 400,000 to
   700,000 a day (estimate). It can be queued before the present backlog is done; its works come after it.
   This is titles and abstracts and the full text of PMC and the like. The PDFs come much more slowly (see below).
3. **Then further back,** within the agreed 20 TB and after a measured slice (see "Storage forecast"). Set
   `GARRULUS_FIRST_YEAR` on both apps, restart them, and run `BACKFILL` with `"toYear":1999`. About 2.5 million works. 1750 is
   a good first year: scientific names count from 1753 (plants) and 1758 (animals). Until `GARRULUS_FIRST_YEAR` goes down no
   import can go back before 2000: `BACKFILL` raises an earlier `fromYear` to it.

Journals followed after an import get no history from OpenAlex by themselves. To stay complete, step 2 has to be repeated after
new journals were followed; it reads the snapshot again and creates only the works that are missing.

### Storage forecast (first version, 2026-12-24)

What is measured: 64,817 stored PDFs take 169 GB, 2.61 MB each (open 3.49, closed 1.61). On the 20 busiest hosts 85% of the
tries gave a PDF. OpenAlex names a PDF for these open works of the followed journals (24 December 2026):

| Published | Works | With a PDF link | Store at 2.61 MB each |
|---|---|---|---|
| before 1900 | 84,095 | 50,924 | 0.11 TB |
| 1900 to 1949 | 310,524 | 93,581 | 0.21 TB |
| 1950 to 1979 | 766,294 | 144,322 | 0.32 TB |
| 1980 to 1999 | 1,357,500 | 312,640 | 0.69 TB |
| **before 2000** | 2,518,413 | 601,467 | **1.3 TB** |
| 2000 to 2009 | 1,264,270 | 419,759 | |
| 2010 to 2026 | 5,827,242 | 3,930,328 | |
| **since 2000** | 7,091,512 | 4,350,087 | **4 to 7 TB** |

- **Since 2000:** some 18% of the works get their full text from another route and need no PDF, which leaves about 3.3 million
  PDFs to ask for. If 50 to 85% of them succeed, the store ends at 4.3 to 7.3 TB. An earlier version of this file said 0.85 TB
  for all years: it projected today's share of works with a PDF, which the daily cap keeps low.
- **The cap sets the pace:** at 5,000 downloads a day for the history the 3.3 million take about 1.8 years, and the store grows by
  about 11 GB a day. The cap was the brake on 24 December (4,860 of 5,000 used by 22:00 UTC). The PDF step took 19 s per PDF that
  gave text, download and waiting included, which kept about one worker busy. At 20,000 a day
  (`GARRULUS_CONTENT_PDF_BACKFILL_DAILY_CAP`) it would be about 5.5 months and 44 GB a day, with four to five workers on PDFs
  (estimate); whether GROBID's machine keeps up has to be tried, 10,000 first. Hosts with very many PDFs take longer, as each is
  asked at most once in 5 seconds.
- **Most PDFs come only through the daily retry.** At 400,000 works a day and 10,000 PDFs a day nearly every work of the history
  finds the cap spent (`CAPPED`). `PDF_PENDING` asks for those later, at most 10,000 works a run
  (`GARRULUS_CONTENT_PDF_PENDING_PER_RUN`, default 2,000). On garrulus.app it is switched off
  (`GARRULUS_CONTENT_PDF_PENDING_CRON=-`) until Markus agrees to the first catch-up, so until then a capped PDF is not asked again.
- **Before 2000 the size per PDF is unknown.** The 1.3 TB assume today's 2.61 MB. Old papers are mostly scans, which can be
  several times larger: at twice the size it is 2.7 TB, at five times 6.7 TB.
- **All years together: 6 to 14 TB.**
- **Without PDFs** the years before 2000 are small: about 4 GB of search index with its copy, plus the database rows.

**Agreed (Markus, 2026-12-24): up to 20 TB** on the NFS, which has more than 50 TB free but is shared with other applications. If it
turns out to be a lot more, ask Markus first. What follows from it:

1. Set `GARRULUS_CONTENT_PDF_MAX_STORE_BYTES=20TB` on the VM; the default is blank, so nothing would stop the store. At the
   limit the route downloads nothing more and writes the admin notice `PDF_STORE_FULL`.
2. Run `scripts/storage-forecast.sql` on the VM now and then (reads only): PDFs stored and still due, the size per PDF by
   publication period, the size of the database per work.
3. Before the full import of the years before 2000, import a slice of the snapshot (`"files":50`), let its PDFs come in, and run
   the script again. It gives the real size of the old PDFs. Go on when the new forecast stays within 20 TB.

## Work on other machines

- **A second indexer: no.** The indexer is one process by design. At start it puts every running task back in the queue, and
  the spacing per publisher lives in its memory, so two of them would ask a publisher twice as fast as agreed.
- **Name finding: yes, for rollouts.** `finder-service` can run on another machine, as Immich does with its machine learning
  (ADR-0018, off by default). A new finder version reads all works again, which costs some 12 hours of one core (estimate).
  It does not speed up today's queue.
- **GROBID: yes, already.** It is a separate HTTP service (`GARRULUS_GROBID_URL`) and by far the heaviest step per article, so it
  is the better candidate for a fast machine when many PDFs wait. One address is supported, without a fallback.
- **CLB matching:** `GARRULUS_CLB_MATCH_BASE_URL` points the indexer at a match service of its own. It is meant for development
  so far, but it would also remove the dependency on api.checklistbank.org.
