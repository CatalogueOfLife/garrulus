# ADR-0004: Onboarding gate, harvest windows, budget and keyless limits

Date: 2026-11-15. Status: accepted.

## Context

M2 harvests the registry's journals from OpenAlex and Crossref and resolves content for the new works. This ADR
records what we decided while building it and the facts we verified against the live APIs (2026-11-15).

## Decisions

### Onboarding gate

- `LIVE` and `SWEEP` harvests only visit **onboarded** sources: active, tier CORE or BROAD, `onboarded_at` set
  (`SourceMapper.listHarvestable`).
- A new source, or one promoted to CORE/BROAD, first gets an `ONBOARD_SOURCE` task: an import of the last **120 days**
  at `BACKFILL` priority. Its works get origin `ONBOARDING` and **never notify**. `onboarded_at` is set when the last
  page is done; only then does the daily harvest pick the source up.
- The seeder, `ADD_SOURCE` and the admin `PATCH /api/admin/sources/{id}` all enqueue the same task with the dedup key
  `onboard:<sourceId>`, so it is queued at most once.
- Without the gate, a promoted journal would flood users with its back catalogue as if it were news, and the
  daily harvest would compete with the import for the budget.

### Continuation tasks are harvest checkpoints

- A harvest task fetches **one page**, enqueues its own continuation with the next position (batch, cursor or page,
  run id) and completes. A crash re-runs at most one page; delivery is at-least-once and the upserts are idempotent.
- The dedup keys encode the position, so a re-run page re-enqueues the same key and the queue absorbs it:
  - OpenAlex: `harvest:openalex:<window>:<from>:<batch>:<pos>`, with `<pos>` = `c<12 hex of SHA-1(cursor)>`,
    `p<page>` or `start` for the first page of the next batch.
  - Crossref: `harvest:crossref:<date>:<batch>:<pos>`.
  - Onboarding: `onboard:<sourceId>:<pos>`.
  - A continuation carries the exact `ids` of its batch (OpenAlex source ids, Crossref ISSNs), fixed on the first page of
    the batch, so a source added meanwhile does not shift it. A payload without `ids` (M2) slices the current list.
  - Continuations keep the priority of their task (a LIVE harvest stays LIVE). Onboarding continuations run at
    `REPROCESS`, above the `BACKFILL` works they create; the first onboarding task keeps its caller's priority.
  - A deferral at the same position adds `:d<retryAt epoch seconds>`, because the running task already holds the key
    of its own position.
  - An outage (a retryable HTTP failure that outlasted the HTTP layer's retries) re-enqueues the same page after
    `garrulus.harvest.outage-delay` (30 minutes) under `<position key>:r<epoch minute>`, with the run `DEFERRED`;
    any other failure marks the run `FAILED` before the task is retried or goes `DEAD`. A name that does not resolve
    counts as an outage only for the fixed API hosts (`api.openalex.org`, `content.openalex.org`, `api.crossref.org`,
    `api.checklistbank.org`); for any other host it stays non-retryable.
  - A Crossref outage re-enqueues its page with its cursor like the others, marked `"resumed":true` (amendment,
    2026-12-24; before, the batch started over, and with Crossref refusing half of the calls a batch of several pages
    never got to its end). A cursor is `<time of the last work>,<its DOI>` in Base64 and was still good after 30 minutes.
    If Crossref refuses it (4xx), the batch does start over.
- The scheduler's first tasks are `harvest:openalex:<LIVE|SWEEP>:<date>`, `harvest:crossref:<harvested day>`,
  `openalex-recheck:<date>` and `seed-sources:<yyyy-MM>`.
- The scheduler skips an OpenAlex window while a chain of it is still QUEUED or RUNNING (`TaskMapper.countLive`, a
  payload match on `window`), so a run that outlasts the day is not started again on top of itself; the windows
  overlap, so the next fire covers what a skip left out.
- Crossref is never skipped, because its days do not overlap and a skipped day would be lost: each fire enqueues every
  day from the one after the latest non-FAILED `CROSSREF` run up to yesterday (at most 14 days back, only yesterday
  when there is no run yet), each under its own dated key, so a re-fire adds nothing. A day whose run FAILED (its task
  went `DEAD`) is therefore retried only while no later day has succeeded; once a later day has a non-FAILED run, the
  failed day is not enqueued again.
- **Amended 2026-12-24: a failed day is always read again.** Each fire enqueues every one of the last 14 days (since the
  first `CROSSREF` run ever) that has neither a DONE run nor a QUEUED or RUNNING task for it
  (`HarvestRunMapper.missingDays`), whatever happened on the days after it.
- Windows: LIVE re-reads the last 120 days, SWEEP the last 400. They overlap on purpose: a late-indexed or updated
  work is caught by the next window, and the upsert never changes `origin` or `first_seen_at`.

### Budget: the source of truth is OpenAlex's headers

- `X-RateLimit-Remaining` and `X-RateLimit-Credits-Used` are **credits**, 1 credit = $0.0001. USD comes in
  `X-RateLimit-Cost-USD` and `X-RateLimit-Remaining-USD`. Our own price table (singleton $0, list or group-by
  $0.0001, content download $0.01) is used only when a response carries no credits header.
- `api_usage` stores the spend per service and UTC day, and the last remaining USD. A call is refused before it is
  sent when the day's cap (`garrulus.openalex.max-daily-usd`) or the reported remainder would be exceeded; content
  downloads additionally keep the `content.reserve-usd` free.
- A **spent day** defers the task to the next **00:05 UTC**. A **final 429** (after the HTTP layer's retries) defers
  it by **15 minutes**, without marking the day spent. Work is deferred, never failed into `DEAD`.
- The harvest handlers defer their own pages. For every other handler the dispatcher does it: a
  `BudgetExhaustedException`, also as the cause of another exception, puts the task back to `QUEUED` at its `retryAt`
  without using an attempt (fenced by the attempt number like completion and failure).

### OpenAlex `corpus` is not used

The design's query adds `corpus=all`. OpenAlex documents `corpus` on works requests (verified 2026-11-15): `core`
(the default, about 320M curated works), `expansion` and `all` (core plus the Walden expansion of about 190M works,
mainly datasets and single-repository records, formerly XPAC). We send no `corpus`, so we harvest the core. Journal
articles of the registry's sources are core works; the expansion would mostly add datasets and repository copies,
which `type:article|review` and the source filter exclude or duplicate. Revisit if a source's articles turn out to be
missing from the core.

### Deployment is not part of M2

M2 runs on a developer machine against the dev database (`docs/archive/dev-checks/m2-dev-run.md`). Deployment, and with it the public
URL (`garrulus.catalogueoflife.org` is only proposed), move to the first deployment milestone.

### Crossref

- Repeated `issn:` filters are **ORed**. Verified 2026-11-15: ZooKeys 8,542 + Zootaxa 50,404 = 58,946 works in one
  query with both ISSNs. We therefore ask for 40 ISSNs per request.

### OpenAlex without an API key

Measured on the keyless pool (2026-11-15):

- The budget is **$0.10 per day per IP**, ten times less than with a free key.
- A group-by call returns only its **first page (200 groups)**, so the registry seeding sees a truncated
  list and says so.
- Page paging is **capped at 10,000 results**; cursor paging needs a key. A capped batch is logged and noted on the
  harvest run (`truncated at 10000 results (no API key)`).
- `id` is **not a valid sort field**, so pages are sorted by `publication_date:desc` only. Works sharing a date can be
  skipped across a page boundary; the overlapping 120 and 400 day windows mostly heal that.
- **Recommendation: use a free API key** (`OPENALEX_API_KEY`). It lifts all four limits and is still free.

### Licences and retention

- Blobs (raw and `Document` JSON) are kept only for open licences: `cc-by`, `cc-by-sa`, `cc0`, `public-domain` and,
  since 2026-12-02, `ogl`, the UK Open Government Licence (any version; it allows reuse with attribution, as CC BY)
  (`garrulus.content.open-licences`). Otherwise the `content` row keeps hashes, URL and licence with
  `retained=false`, and the text is re-fetched when names are found (M3).
- The PMC open data bucket is laid out as `PMC<id>.<v>/` holding `.xml`, `.json`, `.txt` and `.pdf`. The licence is the
  `license_code` in the JSON; we read it before fetching the XML.
- **Amended 2026-11-29: the work's licence is the article's.** From OpenAlex it is the best open-access location's
  licence only when that location is the published version (or gives no version), else the publisher's own location's
  (`primary_location`), which may have none. OpenAlex labelled closed Zootaxa articles `public-domain` because their
  best OA location is the Plazi treatment on Zenodo (a submitted version); that licence opened the OpenAlex TEI of the
  article for retention. Migration `V3` drops such stored licences (best OA URL on plazi.org or Zenodo, DOI not a Zenodo
  one) and un-retains an OpenAlex TEI kept on them.

### Local GROBID on publisher PDFs is not in M2

Design route 5 (GROBID on `best_oa_location.pdf_url`) is left out:

- The roadmap names routes 1 to 4 for M2, and they cover the open-access journals the CORE tier is made of
  (Pensoft, PMC, Europe PMC, OpenAlex TEI).
- GROBID TEI carries no italics (ADR-0002), so it is the weakest input for the finder and needs its own tuning (mode B).
- Fetching publisher PDFs needs per-host politeness, robots.txt handling and blocklists, and the licence is often
  not machine-readable there. That is a project of its own.
- Works without a route end at `ABSTRACT_ONLY` or `NO_TEXT`. Route 5 can be added later behind the same route SPI.

## Consequences

- Nothing is scheduled unless `garrulus.harvest.enabled` (env `GARRULUS_HARVEST_ENABLED`) is true; it defaults to
  false. Handlers run for tasks enqueued by hand, so the pipeline can be driven step by step through
  `POST /api/admin/tasks`.
- Curating the registry (`GET`/`PATCH`/`POST /api/admin/sources`) is the only way a source enters the harvest after the
  seed; demoting a source stops its harvests at the next batch listing.
- Keyless operation works for a small registry and is truncated for a large one; run with a key.
