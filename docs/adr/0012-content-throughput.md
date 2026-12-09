# ADR-0012: Content throughput: Europe PMC asked in batches, claims by turns per publisher

Date: 2026-12-09. Status: accepted.

## Context

The `RESOLVE_CONTENT` backlog on garrulus.app grew faster than it was worked off (16 workers, `RESOLVE_CONTENT=10`).
The per-host spacing of `PoliteHttp` stays as it is: politeness is not up for trade.

- **No OpenAlex or Crossref bottleneck.** `RESOLVE_CONTENT` makes no `api.openalex.org` call. It makes one
  `content.openalex.org` call only for TEI of CORE works that are not BACKFILL. Crossref is asked only for SciELO DOIs.
- **Europe PMC was the bound.** Almost every work cost one or two single-DOI searches at www.ebi.ac.uk, spaced 200 ms:
  the `lite` search of `PmcidResolver` and the `core` search of the abstract top-up. That caps the process at about
  5 searches a second, i.e. 150 to 170 works a minute, whatever the worker count (measured in `docs/m5-dev-check.md`).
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
