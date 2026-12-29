# ADR-0012: Content throughput: Europe PMC asked in batches, claims by turns per publisher

Date: 2026-12-09. Status: accepted.

## Context

The `RESOLVE_CONTENT` backlog on garrulus.app grew faster than it was worked off (16 workers, `RESOLVE_CONTENT=10`).
The per-host spacing of `PoliteHttp` stays as it is: politeness is not up for trade.

- **No OpenAlex or Crossref bottleneck.** `RESOLVE_CONTENT` makes no `api.openalex.org` call. It makes one
  `content.openalex.org` call only for TEI of CORE works that are not BACKFILL. Crossref is asked only for SciELO DOIs
  (100 at a time since 2026-12-25, see the amendment at the end).
- **Europe PMC was the bound.** Almost every work cost one or two single-DOI searches at www.ebi.ac.uk, spaced 200 ms:
  the `lite` search of `PmcidResolver` and the `core` search of the abstract top-up. That caps the process at about
  5 searches a second, i.e. 150 to 170 works a minute, whatever the worker count (measured in `docs/archive/dev-checks/m5-dev-check.md`).
- **One publisher could fill every slot.** Routes run one after another on one worker, and a wait for a host's slot
  holds the worker. Claims went in id order, so a backlog of one publisher (a Pensoft onboarding) filled every
  `RESOLVE_CONTENT` slot. Those tasks then queued on one 1 s limiter while the other journals waited.

## Decisions

- **Europe PMC is asked in batches** (`EuropePmcProbe`, table `europepmc_probe`, V12).
  - A DOI without an answer younger than 3 days (`garrulus.content.europepmc-probe.ttl`) is asked together with up to
    19 DOIs of the next due `RESOLVE_CONTENT` tasks, in claim order, that have no answer: one `core` search
    `DOI:"a" OR …` of 100 records. This reuses `DoiBatching`, as `EuropePmcLinkLookup` already did.
  - One batch is asked at a time (one indexer process), and a worker waiting for it usually finds its DOI answered.
  - The answer folds the records of a DOI. The PMCID is that of an open-access record if there is one; the open-access
    flag needs a record with a PMCID; any PMID; the first abstract.
  - A miss is kept only when its page was complete. When the page was cut, the asking work's DOI is asked again alone.
  - The abstract is kept only for a work that had none.
  - The Europe PMC route, the PMC route and the top-up all read it. The TTL is below the 7-day re-check, so a re-check
    asks again.
  - Works without a DOI keep their PMCID search, and the top-up keeps its PMID search when the DOI's answer has no
    abstract.
  - Effect: about 0.05 Europe PMC searches per work instead of 1 to 2, at the same 200 ms spacing.
- **Claims take turns per publisher** (`TaskQueue.claimSpread`, `garrulus.indexer.spread-types`, default
  `RESOLVE_CONTENT`).
  - Among the first 2000 due tasks (`spread-scan`), a task of a spread type belongs to the group of its work's DOI
    prefix, or of its journal when the work has no DOI.
  - Within each priority it gets turn n (the n-th queued task of the group) plus the group's RUNNING tasks. The claim
    takes the lowest turns, then the queue order.
  - Priority still comes first. Other task types are groups of their own (turn 1) and keep the queue order. A
    publisher alone still gets every slot: it is not a cap.
  - A DOI prefix is a proxy for the host (`10.3897` is Pensoft). A backlog deeper than the scan window is not spread
    beyond it.
- **Measured, not guessed.** `PoliteHttp` counts, per limiter key, requests, the wait for the host's slot, answer time,
  retries and answers by class. The content routes and top-ups count calls, hits and time. `HttpStatsLogger` writes one
  INFO line every `garrulus.http.stats-interval` (10m) and stores the same rows in `http_stats` (V13, kept 7 days):
  `web` cannot ask the indexer (the apps never call each other) but reads the table for `/api/admin/http` and the
  Status page. The status also carries `taskFlow` per task type (due by priority, waiting, done in the last hour and
  day, run time percentiles, the oldest due task), from the `task` table alone.
- **Not done:**
  - Pensoft keeps its place before Europe PMC.
  - No new publisher-PDF route (Crossref text-mining links + GROBID). It adds coverage, not throughput, and ADR-0004's
    conditions (robots.txt, blocklists) still hold.

## Consequences

- With Europe PMC out of the way, more `RESOLVE_CONTENT` slots add parallelism across hosts, and the limiters keep each
  host's spacing. A sleeping virtual thread costs little.
- The deploy may raise `GARRULUS_INDEXER_WORKERS` and the `RESOLVE_CONTENT` cap (proposed: 32 workers, cap 24,
  `GARRULUS_INDEXER_DB_POOL` 40, after checking Postgres `max_connections`). Read the `HttpStats` lines before and after.
- `web` validates the schema, so it is deployed with V12 as well.

## Amendment 2026-12-11: the PMC bucket first, NCBI's ID Converter as fallback

- **Why.** With the DOI lookups batched, the wait for www.ebi.ac.uk's slot on garrulus.app came mostly from the Europe
  PMC route: one `fullTextXML` download per open-access PMC article, before the PMC bucket route was asked. Europe PMC
  has no mirror, but NCBI serves the same PMC articles from its open data bucket on AWS (`pmc-oa-opendata`) and maps
  DOIs to PMCIDs with its PMC ID Converter (up to 200 ids a request).
- **Order.** `PmcBucketRoute` is `@Order(2)`, `EuropePmcRoute` `@Order(3)`: Europe PMC's full text only for articles the
  bucket lacks. The bucket's spacing drops from 100 ms to 25 ms (three requests an article; S3 is no fragile host).
- **Any PMCID for the bucket.** `PmcidResolver.anyPmcid` gives the work's PMCID, else the probe's, open access or not:
  the bucket (open access subset and author manuscripts) is the test, its `license_code` the licence, and
  `LicencePolicy` still decides what is kept. A closed PMCID costs one empty listing. A PMCID the bucket holds is
  stored on the work.
- **Fallback.** When the probe meets a retryable problem (the service register holds Europe PMC down, a 5xx, a
  timeout), `NcbiIdConverter` gives the PMCID: batched with the next due `RESOLVE_CONTENT` DOIs (up to 100), spaced
  350 ms (NCBI's 3 requests a second without a key), `tool=garrulus`, `email` only from `NCBI_EMAIL`; answers kept in
  memory for an hour, never in `europepmc_probe`. It knows nothing of open access or abstracts, so the Europe PMC
  route and the top-up still depend on Europe PMC and meet its outage as before. If the converter fails too, Europe
  PMC's problem propagates. Switch: `GARRULUS_NCBI_IDCONV_ENABLED` (true); service register id `NCBI_IDCONV`.
- **Not done.** No PubMed abstracts through E-utilities, no alternating of the probe between the two (NCBI gives
  neither the open-access flag nor abstracts), the Europe PMC layer unchanged.
- **Check after deploy.** The Status page's "Outbound HTTP": less wait and fewer calls at www.ebi.ac.uk, more at
  `pmc-oa-opendata.s3.amazonaws.com`, content step `PMC` taking the hits `EUROPEPMC` had; `taskFlow`
  `RESOLVE_CONTENT` `doneLastHour` before and after.

## Amendment 2026-12-24: the head of the queue is read per type

- **Why.** Claims run one after another (`TaskDispatcher.poll` is synchronized), so the time of one claim bounds the
  pace of the whole indexer. On garrulus.app a claim took about 250 ms and gave out one or two tasks: 5 tasks a second in
  all, 9 of the workers busy, and every short task (`MATCH_NAMES`, `EVALUATE_HITS`, most `RESOLVE_CONTENT`) showed the same
  run time of 0.25 s, because `started` is the time the claim began. The claim walked `task_claim_idx (priority, run_after,
  id)` and dropped the types at their cap row by row: with `LINK_WORK` at its cap, its 244,000 due tasks at `BACKGROUND` stood
  in front of the whole `BACKFILL` in every claim. Each cap added for throughput made this worse.
- **Decision.** The claim index starts with the type (`task_claim_type_idx`, V38, replacing `task_claim_idx`), and `claim`
  and `claimSpread` read the first due tasks of each claimable type and merge them in queue order. The order of claims is
  the same as before. The Europe PMC and NCBI look-ahead (`EuropePmcProbeMapper.upcoming`) reads one type and gains the
  same way.
- **One claim fills every free worker.** Before, a batch was as large as the tightest remaining cap of any type, 1 or 2
  tasks with the default caps. The claim now gets the free places per type and takes up to that many of each.
- **Measured** on a synthetic queue of the live shape (9 million tasks, 1.32 million `RESOLVE_CONTENT` and 244,000
  `LINK_WORK` due, 92,000 re-checks waiting, Postgres 19, everything cached): `claimSpread` 60 ms before, 8 ms after, for up
  to 8 tasks instead of 1 or 2. Rows scattered over a table as old as the live one cost more, so the gain there is larger.
- **A trap.** The head's `LIMIT` is now an expression, which the planner cannot estimate; with a plain join to `work` it
  hashed the whole table (235 ms). The works are therefore looked up row by row (`LEFT JOIN LATERAL ... LIMIT 1`).
- **Check after deploy.** `taskFlow` `medianSeconds` of `EVALUATE_HITS` and `MATCH_NAMES` well below 0.1 s, and the sum of
  `doneLastHour`. Only then is it worth raising the `RESOLVE_CONTENT` cap.

## Amendment 2026-12-24: what a run could not ask is asked again later

- **Why.** Journal hosts are asked once in 5 s or more, so ten workers with PDFs of one host queued behind each other. On
  garrulus.app requests to journals.plos.org waited 185 s on average and up to 300 s in 24 hours; the wait counted against
  the PDF's `download-timeout` (5m), so 38 of 133 ended as "no answer" with nothing sent, and all that time the worker and
  the download's place in the daily cap were taken.
- **Decision.** The wait for the spacing no longer counts as download time, and the PDF route waits for it at most 30 s (or
  one interval). Past that the candidate is `BUSY`: the cap place is given back, the work goes on with its abstract, and
  `RESOLVE_CONTENT` runs again (`"retry":k`, at most 3 times, same priority) when the host may have a turn. The limiter
  tells each work it sends away another time, one interval apart, so a host with 1,000 PDFs waiting keeps no worker
  and still gets one request an interval. The times are a hint, kept in memory only: a returning work may be sent away
  again, and after the third time the daily `PDF_PENDING` has it.
- **A new article does not queue behind the backfill.** At `LIVE` priority the repeat comes after an hour at most.
- **An outage does not cost a backfill work its text.** A route or top-up that is down was skipped, and only new works of
  followed journals were ever looked at again: every backfill work resolved while Europe PMC was held down (and with the
  service register they pass quickly then) stayed at its title or abstract. The run is now repeated 6 hours, a day and 3
  days later as long as it meets an outage. A spent daily cap is left out: Springer's 100 a day would repeat most of the
  backfill for nothing.

## Amendment 2026-12-25: 50 DOIs a batch

- **Why.** Europe PMC was slow and uneven on 2026-12-24 (garrulus.app: 5 s an answer on average, 0.7 s before), and one
  batch is asked at a time: about seven of the ten `RESOLVE_CONTENT` workers were in the PMC route, mostly waiting for it.
  The time varies far more than it grows with the DOIs asked: nine searches of 20 DOIs took 0.8 to 27 s (median 9.0, mean
  11.7), nine of 50 in turn with them 2 to 54 s (median 7.9, mean 14.5).
- **Decision.** `EuropePmcProbe.BATCH` is 50 (was 20): by those means about half the time per DOI. A batch
  ends earlier at 3,000 characters of DOIs, since the search is a GET (100 DOIs in a URL of 4,478 characters were answered too).
- Still one batch at a time and at the same spacing: Europe PMC gets fewer requests, never more.
- **The batches must look further than the claims.** They took their DOIs from the first 500 tasks of the queue, but claims take
  turns by publisher among the first 2,000 (`garrulus.indexer.spread-scan`). The first 500 were soon all asked, tasks of
  the large publishers waiting for their turn, while a work of a small publisher was claimed as soon as it came among
  the 2,000, never asked along. On garrulus.app 15,173 requests an hour were sent for 16,023 works (12:40 to 13:40 UTC), and a task
  waited 1.6 s for them instead of 0.1 s. The batch now looks at the first `spread-scan` + 1,000 tasks, in queue order. A
  simulated queue of 400 publishers gives 1.2 works a request with 500, 32 with 2,000 and 50 with 2,500 or more. The NCBI
  look-ahead uses the same range. The query takes 0.5 to 2 ms, and about 50 ms when every work in the range has an answer (a
  million queued tasks, Postgres 19, cached).

## Amendment 2026-12-25: Crossref in larger batches

Since Garrulus adapts its pace to Crossref's refusals (`docs/harvest.md`), it sends about 700 requests an hour, and everyone waits in
the same line. On garrulus.app (16:30 to 17:32 UTC) 416 of 741 requests were the SciELO top-up, one per article for its PID, and most
others were identifier lookups of 20 DOIs. A SciELO article waited 73 s; while the queue passed SciELO's journals they held 8 of the
10 content workers, and content fell to about 4,000 works an hour.

- **The number of requests is what counts, not their size.** Lists of 50 and 100 DOIs took 5.6 to 7.4 s, one of 6 took 3.0 s.
- **SciELO's PIDs are asked in batches** (`ScieloPids`): a DOI together with up to 99 SciELO DOIs of the next `RESOLVE_CONTENT`
  tasks (`select=DOI,alternative-id`), looking as far as the Europe PMC batches do. Answers are kept a day in memory. The PID
  in an old SciELO DOI is no substitute: `10.1590/s0100-204x2017001100017` is article `S0100-204X2017001101109`.
- **Identifier lookups ask 100 DOIs at a time** instead of 20.
- A list holds at most 4,000 characters of DOIs: an address of 5,900 characters was answered.
- **Plazi came next.** With that deployed, content did 88,600 works an hour (21:12 to 22:12 UTC, no longer held up by SciELO), but only
  6,700 works an hour got their identifiers: Plazi was asked for one DOI a second. It takes several quoted DOIs in one filter
  and answers 50 as fast as one, with the same article ids, so `PlaziLookup` now asks 50 at a time.

## Amendment 2026-12-27: one worker at most waits for a slow host

On garrulus.app 2 to 3.5 of the 10 content workers did nothing but wait for pbsociety.org.pl for three hours (02:30 to 05:30 UTC; about
500 requests and 6,900 to 12,600 s of waiting an hour). The 30 s of the amendment of 24 December let six requests queue behind each
other at the usual spacing of 5 s. Such a queue comes and goes with the journals the backfill passes: at noon it was 0.3 workers.

- **Decision.** The first request of a PDF waits for the spacing 3 s or one interval, whichever is longer. So one worker at most waits for
  a slow host, which is enough to use every turn while works for it keep coming; the next one is `BUSY` and comes back at the
  host's turn. The host gets as many requests as before, never more.
- **A download that has begun waits 30 s as before**, for a redirect hop or a retry: the host has answered already, and one that fails
  must be seen as down, not as busy.
- **More works are sent away, so being busy may not cost them their PDF.** Repeats for a busy host are counted apart from those after an
  outage, six instead of three; the last three are 6 hours, a day and 3 days apart at least, when the host's queue is shorter.
- The price is that a work sent away is resolved once more, with the routes and top-ups before the PDF asked again (Europe PMC's
  answers are kept, see above).

## Amendment 2026-12-27: old DOIs go into the Europe PMC batches

On garrulus.app content fell to 27,000 works an hour (13:02 to 13:38 UTC) although the day's PDFs were spent: 8 of the 10 workers were in
the PMC route, waiting for the probe, which asks one batch at a time and sent 13,400 searches an hour for 30,900 works, 2.3 a search.

- **Why.** A DOI with other signs than letters, digits and `._/-` was asked alone, never along: `10.1016/s1471-4922(00)01855-9`, SICI
  DOIs with angle signs. In articles of around 2000 they are common (25 of 190 works in a row). Claims take turns by publisher,
  so those of the large publishers wait at the head of the queue; more than 100 of them there took all places the look-ahead has,
  and even plain DOIs were asked nearly alone.
  A simulated queue of 400 publishers with 13 % such DOIs had 416 of them in front and 1.7 works a search; with them in the
  batches 47, as without any.
- **Decision.** Europe PMC is asked for DOIs in double quotes, which carry these signs: every DOI without a quote, backslash, white space
  or control character goes into the batches (`DoiBatching.eachQuoted`), in the probe and in the identifier lookup. The few others
  are left out in the query that looks ahead, so they take no place. A search refused with a 400 is asked again in parts.
- **Checked** on Europe PMC: 25 such DOIs gave the same records together and one by one; 48 SICI DOIs (2,972 characters, a URL of 4,897)
  were all found in 1.7 s.
- Crossref, OpenAlex, Plazi and NCBI are asked in lists of another form and keep the narrow rule.

## Amendment 2026-12-29: no worker waits for another without end

On garrulus.app content stood still from 03:01 UTC: 8 of the 10 content workers hung for hours, all with new articles of one journal
(Journal of Experimental Biology), about 700 works an hour instead of 54,000. A thread dump showed two of them waiting for each other
and six queued behind.

- **Why.** Before a PDF is asked for, two files of its site are read once a day, `robots.txt` and the TDMRep file, each under a lock
  so that one worker reads it. The TDMRep file is read under the crawling policy: its lock first, then that of robots.txt. A
  robots.txt is read under the caller's refusals, and the PDF route's refusals ask the TDMRep file: the locks the other way round.
  It needs both files to be a day old within the same seconds, which the daily harvest brings about: it asks a journal's site at the
  same time every day, first for one file and then for the other.
- **Decision: one order.** While a worker reads a robots.txt, the TDMRep file is neither read nor waited for: the rules in memory
  count, however old, and an unknown file reserves nothing for the robots.txt itself. Every hop of the page or PDF is asked about on its own, as before.
- **Decision: a limit on every such wait.** A worker waits 2 minutes at most for another one that reads a rule file (each has a minute to
  load), then its work comes back later. Nothing is remembered against the site.
- **Decision: a limit on the whole task.** `RESOLVE_CONTENT` is stopped after 30 minutes (`garrulus.indexer.type-timeouts`): GROBID may
  take 5 minutes for one PDF, and a work can have several. A stopped run is a failed attempt, whatever its handler made of the
  interrupt, and none of its cut-off requests counts as an answer. The next hang, whatever its cause, so costs minutes, not a night, and
  leaves its place in the log.
- **Not stopped, only shown:** harvests and imports may run for hours. The admin Status page names every task that has run for over an hour.
