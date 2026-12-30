# PDF route

Article PDFs read by a local GROBID (M6d phase 3, ADR-0013 amendment).

## The history: downloading and reading apart

A new article gets its PDF inside its `RESOLVE_CONTENT`, so its full text is there when its alert goes out. The works of
the history (origin `BACKFILL`) and the catch-up do not (since 2026-12-30, ADR-0013 amendment); their PDF goes through
tasks of its own, so that a slow site or GROBID never holds the articles up, nor one of the two the other:

1. **`RESOLVE_CONTENT`** stores the work with what the other routes and its abstract give and names it at once. Of its PDFs
   it takes only a stored one whose TEI is kept; it downloads nothing and does not call GROBID. (A `reprocess` run, which
   replaces a full text that is gone, does both: it needs the answer.)
2. **`PDF_PENDING`** fills the queue of downloads (below, "Tasks"). It is the only way a PDF of the history is asked for:
   with `GARRULUS_CONTENT_PDF_PENDING_CRON=-` none is.
3. **`PDF_FETCH`** (`{"workId":n}`, key `pdf:fetch:<id>`) asks the candidates in their order until one gives a PDF, stores
   it (`STORED`) and queues `PDF_READ`. GROBID may be down. Every download counts against `backfill-daily-cap`, also that of
   a work that is not of the history, so the catch-up never uses up the new articles' downloads. A busy host is waited
   for (the task comes back at its turn, for at most a day); a host that is down or a spent cap ends the task, and
   `PDF_PENDING` takes the work up again a day later; a full store defers it a day.
4. **`PDF_READ`** (`{"workId":n}`, key `pdf:read:<id>`) has GROBID read the stored PDF, keeps the TEI, stores the full text
   as `RESOLVE_CONTENT` does and queues `FIND_NAMES`: such a work is named twice, first from its abstract. A PDF without a
   readable text sends the work back to `PDF_FETCH` when it has another candidate. GROBID down: the tasks wait, the PDFs
   stay stored, the downloads go on.
   A PDF whose `PDF_READ` failed for good comes back once a day.

There are two limits: downloads a day (`backfill-daily-cap`, `host-daily-caps`), and how many PDFs GROBID reads at once
(`PDF_READ` in `GARRULUS_INDEXER_TYPE_LIMITS`, 2; new articles' PDFs come on top). `PDF_FETCH=4` there is how many downloads
run at once. **A server that sets `GARRULUS_INDEXER_TYPE_LIMITS` itself must list both**, else they may take every worker
and GROBID gets that many PDFs at once. The Status page shows both as steps (calls, hits, time), the Tasks page their
queues. Follow-ups keep priority (`BACKFILL` for the history, `REPROCESS` for the others) and `run_after`.

## The route

- PDF route `PDF` (M6d phase 3, V20, ADR-0013 amendment; `content/pdf`): the article PDF, read by a local GROBID, in
  `RESOLVE_CONTENT` after every structured route (OAI JATS 0, Pensoft 1, PMC 2, Europe PMC 3, the paid OpenAlex TEI 4;
  `PdfRoute` is `@Order(5)`) and before the institutional route; free, no keys. Off without `GARRULUS_GROBID_URL`
  (`garrulus.content.pdf.grobid-url`, blank, one WARN; run the lightweight CRF image bound to 127.0.0.1 as for gnfinder,
  `docker compose --profile grobid up -d grobid` locally on 8070) or with `GARRULUS_CONTENT_PDF_ENABLED`
  (`garrulus.content.pdf.enabled`, true). Properties: `garrulus.content.pdf.max-bytes` (104857600; a larger body is
  read no further, `TOO_LARGE`; it replaces the global response cap for that request, mind the heap with
  `RESOLVE_CONTENT=10`, `PDF_FETCH=4` and `PDF_READ=2` PDFs of that size), `download-timeout` (`GARRULUS_CONTENT_PDF_DOWNLOAD_TIMEOUT`, 5m: one
  download, headers and body, every hop and retry, is cut off past it and the candidate is `DOWN`, no refusal; the wait
  for the host's turn does not count),
  `grobid-timeout` (`GARRULUS_CONTENT_PDF_GROBID_TIMEOUT`, 5m: GROBID not done with one PDF by then marks it
  unreadable for that version, `UNREADABLE`; only connection refused, other I/O failures, 503 and a failing
  `/api/version` are outages, and an interrupt is one too and never marks a PDF), `daily-cap`
  (`GARRULUS_CONTENT_PDF_DAILY_CAP`, 5000 downloads a UTC day for new works, `api_usage` `PDF`) and
  `backfill-daily-cap` (`GARRULUS_CONTENT_PDF_BACKFILL_DAILY_CAP`, 5000 for the history and the catch-up, `api_usage`
  `PDF_BACKFILL`; stored copies count in neither; spent: the candidate is `CAPPED`, nothing is asked and the task goes
  on without the PDF, `PDF_PENDING` asks it again a day later), `host-daily-caps`
  (`GARRULUS_CONTENT_PDF_HOST_DAILY_CAPS`, blank: `host=n,...` by limiter key, i.e. a host name, `*.pensoft.net` or
  `zobodat.at` for that site and its subdomains: such a host's downloads count in `api_usage` `PDF_HOST:<key>` and in
  neither of the two caps above, spent: `CAPPED` as above; the VM sets `zobodat.at=<n>` for the ZOBODAT pace), `host-refusals` (5), `sync-cron`
  (`0 10 6 * * *` UTC, `-` = off; `GARRULUS_CONTENT_PDF_SYNC_CRON` by relaxed binding), `pending-cron`
  (`GARRULUS_CONTENT_PDF_PENDING_CRON`, `0 40 * * * *` UTC, `-` = off, behind the harvest switch) with `pending-per-run`
  (`GARRULUS_CONTENT_PDF_PENDING_PER_RUN`, 2000), `max-store-bytes`
  (`GARRULUS_CONTENT_PDF_MAX_STORE_BYTES`, blank = no cap; bytes or a size such as `5TB`: both trees together, summed up at most
  once a minute; reached,
  the route asks nothing, defers a day and writes the admin notice `PDF_STORE_FULL`, one a day), and
  `landing.{enabled,daily-cap,doi-base-url}` (below). `GrobidPdfClient` lives in `content/pdf` (moved from
  `content/institutional`; the institutional route keeps its own `GARRULUS_INSTITUTIONAL_GROBID_URL`).
  - Candidates (`work_pdf_link`: work, URL, origin, licence, repository flag, `last_try`, `outcome`) come from every
    layer in the transaction of the work's write (`PdfLinks.add`: URL normalised by `WebUrls`, over 2000 characters
    skipped): origins `OPENALEX` (every location's `pdf_url`; V20 also seeded the `best_oa_url` that is a PDF), `CROSSREF`
    (`link[]` of type application/pdf), `OAI` (a `dc:identifier`/`dc:relation` that is a PDF or an OJS galley, still never a
    `URL` identifier), `EUROPEPMC` (`fullTextUrlList` pdf; the by-DOI probe adds none), `FEED` (enclosures and links),
    `PAGE` (a page's `citation_pdf_url`, whatever the licence), `MAGTECH`, `ZENODO` (`files.entries` of mime pdf, else
    `<record>/files/<key>?download=1`), `DATACITE` (`contentUrl`), `LANDING`; J-STAGE gives none. A snapshot-backfill
    work gets candidates only when the backfill inserts it. A work merge moves them (`MergeWorksHandler`).
  - Order of tries: open licence (the candidate's, else the work's) first, then repository copies, then the rest,
    `LANDING` last. In `RESOLVE_CONTENT` GROBID's version is asked first (cached an hour, forgotten at once when a conversion is refused or
    lost: connection refused, 503): GROBID down is an outage and nothing is downloaded, not even a landing page. Not asked at all, outcome recorded: a host with a TDM reservation recorded for
    any of its origins (per host name, whatever the scheme or port: `TDM_RESERVED`; also a redirect hop onto one is
    never sent, and a reservation first seen on the PDF answer discards the bytes), a URL the origin's TDMRep file
    reserves (`TdmRep`, `http/`: `/.well-known/tdmrep.json` read before the first PDF or landing request to an origin,
    once a day per origin, in memory and `crawl_host` (`tdmrep_status`, `tdmrep_body`, `tdmrep_fetched_at`, V21), through
    `PoliteHttp` under the crawling policy, at most 64 KB; the first rule whose `location` matches the decoded path and
    query decides, `*` any characters, a final `$` the end, case-sensitive; `tdm-reservation` 1 reserves, another value
    than 0/1 is unset; a file whose first rule is `/`, `/*`, `*`, `/*$` or `*$` with 1 marks the host TDM-reserved, so
    the sweep deletes its closed PDFs; 404, other 4xx, an unparseable file, robots.txt or `search=no` refusing it, a
    body over 64 KB, a refused redirect or an unknown host: no reservation; 5xx, 429, no answer, a file not complete
    within 60 s (`garrulus.http.tdmrep-timeout`, headers and body) or robots.txt
    unreadable: that candidate is `DOWN`, remembered an hour in memory; configured and trusted service hosts are not
    asked) or with
    `pdf_skip_until` (`HOST_SKIPPED`: `crawl_host.pdf_refusals` reaches `host-refusals` in a row, 400 (what
    api.wiley.com answers without a token), 401/403/429, an
    unanswered bot challenge (`ChallengeRefused`, `docs/harvest.md`) or a 2xx HTML page, a 404 is none; skipped 30 days). `ROBOTS` and `SEARCH_OPT_OUT` come from the crawling policy. Also not
    asked, before anything else (not even robots.txt or the TDMRep file), is an **excluded host** (`EXCLUDED_HOST`: a host
    of `garrulus.discovery.feeds.exclude-hosts`, default `zobodat.at`, and its subdomains; a redirect hop onto one is
    never sent either, and the landing fallback never reads one). Only zobodat.at is lifted, and only while
    `garrulus.zobodat.enabled` (`GARRULUS_ZOBODAT_ENABLED`, false) is on, so a PDF link to ZOBODAT from OpenAlex, a feed
    or a DOI is never requested until the consent of ZOBODAT is settled. An `EXCLUDED_HOST` candidate is not tried again
    while its host stays excluded (like the other skips, 30 days), but is due again at once when the host is no longer
    excluded: `PdfRoute` takes it into its next run, and `PDF_PENDING` picks up the ones on zobodat.at when the switch
    is on. A host whose in-flight slot (`garrulus.http.max-in-flight`) is not free within 3 seconds, or whose
    spacing gives this request no turn within 3 seconds or one interval, whichever is longer (another request waits for it
    already; a download that has begun waits 30 seconds for a redirect hop or a retry), leaves the candidate `BUSY`, also when it is the day's first robots.txt or TDMRep read of that origin that waits (the limits are
    handed to those reads, `TdmRep.reserved(uri, slotWait)`; nothing is cached from a busy read; other callers keep
    waiting as long as it takes): nothing is sent, no download is counted against any cap, no refusal, and the worker is
    free at once. When no other candidate has the text, the work is stored as it is (its abstract is named) and
    `RESOLVE_CONTENT` runs again at the same priority when the host may have a turn (`HostBusy.retryAfter`: behind the
    queue as it is, one interval after the last work sent away, so they do not come back together; at least a minute, at
    `LIVE` priority at most an hour; key `content:<id>:retry:<k>`), at most 6 times: from the fourth on no sooner than 6
    hours, a day and 3 days later, when the host's queue is shorter. They are counted apart (`"busy"`) from the three
    repeats after an outage (`docs/content.md`); a `reprocess` run is deferred 30 minutes instead. After that `PDF_PENDING` asks it a day later, like `CAPPED`. Other
    outcomes: `STORED` (downloaded and stored, not converted yet: its `PDF_READ` is to come, or GROBID went down after the
    download; a later run converts the stored copy and sets `OK`), `LOST` (its stored PDF
    is no longer there: removed by hand, or its host reserved TDM; `PDF_PENDING` passes it over), `OK` (converted), `NOT_PDF` (not 2xx and `application/pdf` or a body
    starting `%PDF-`), `DOWN` (5xx, no answer, past `download-timeout`, `ROBOTS_UNAVAILABLE`, the TDMRep file
    unavailable, or the site paused because it keeps failing (`docs/harvest.md`; nothing is sent or counted then): tried
    again, and when every candidate asked was down the route is an outage, 30 minutes), `CAPPED`,
    `TOO_LARGE`, `FAILED`, `UNREADABLE` (GROBID 500/204 or not done within `grobid-timeout`), `NO_TEXT` (TEI without a
    paragraph). A candidate tried within 30 days is skipped, except `DOWN`, `CAPPED` and `BUSY` ones (and an
    `EXCLUDED_HOST` one whose host is no longer excluded). `work_pdf.final_url` (V21)
    keeps the URL that served the PDF when a redirect led elsewhere. Configured service hosts (Zenodo, Europe PMC, PMC, ...) stay exempt from the crawling policy for
    PDFs too, so their TDM header is not read. As for the other non-last-resort routes an outage (GROBID down, all hosts
    down, store full) defers only a reprocess; any other run resolves at abstract level and is repeated (GROBID down, store
    full: content.md, "Repeats after an outage") or comes back through `PDF_PENDING` (its stored, unconverted
    PDF or its `DOWN`/`CAPPED` candidates, a day later) or the rechecks.
  - Store (`PdfStore`, under `garrulus.blobs.dir`): `pdf-open/<sha[0:2]>/<sha256>.pdf` only when both the licence it
    was fetched under (the candidate's, else the work's; `work_pdf.licence`) and the work's own are open
    (`LicencePolicy.isOpen`), else `pdf-closed/` (the indexer only; `web` never serves, links or reads it); next to each PDF
    GROBID's TEI `<sha256>.<grobid version>.tei.xml.gz` (and an `<sha>.<version>.unreadable` marker), so TEI of a closed
    PDF is closed too. A stored PDF is never downloaded again, and its TEI is used before GROBID: the current
    version's, else the newest kept of another version; GROBID reads a stored PDF only when it has no TEI at all (and
    not again for a version that marked it unreadable), so one PDF shared by several works costs one call. **A new
    GROBID version re-runs nothing**; only `PDF_REGROBID` does. The answer is `FetchedContent("PDF", "TEI", tei, ...)`
    under the governing licence (the fetch licence when both are open; else the work's when it has one that is not
    open; else the fetch licence when that is not open; else none), for a stored copy too:
    `RESOLVE_CONTENT` keeps the TEI and document as blobs for an open licence and spools the document otherwise;
    provenance label "PDF (GROBID)". Removing all closed PDFs is deleting the `pdf-closed` folder by hand: a missing file
    is never an error, and a work whose CLOSED row's file is gone is never fetched again (no candidate, no landing
    read, no GROBID; it keeps its names), while an OPEN row whose file is gone is repaired from the candidates. A work
    merge does not move such a CLOSED row (nor the younger's candidate of its URL): it deletes them. A copy between the
    trees keeps the file's modification time.
    The abstract GROBID reads from a closed PDF is not shown: the work's shown abstract comes from its metadata layers
    and top-ups only, and the closed document is spooled for the finder and never retained as a blob (`web` serves
    block text from retained documents only), so a host-specific "no abstract" switch is not needed (checked for
    ZOBODAT, 2026-12-18); only the short snippets around names remain, as for any closed full text.
    GROBID `/api/version` answering 5xx or no answer is an outage; a 4xx or an answer that is no version switches the
    route off until restart (one WARN).
  - Landing fallback (`LandingPdf`, `garrulus.content.pdf.landing.enabled` `GARRULUS_CONTENT_PDF_LANDING_ENABLED` true,
    `daily-cap` `GARRULUS_CONTENT_PDF_LANDING_DAILY_CAP` 2000 landing pages a UTC day, `api_usage` `PDF_LANDING`,
    `doi-base-url` `https://doi.org/`, property only): only for a LIVE work (origin not `BACKFILL`) with a DOI and **no
    candidate at all** (a work whose named links all failed never tries it), once in 180 days (`text_lookup`
    `PDF_LANDING`, found or not). The DOI is resolved and the landing page read like any journal page (robots.txt, the
    crawling policy, TDM and `search=no` honoured, a relative `citation_pdf_url` resolved against the host that answered);
    a link found is stored as origin `LANDING` and tried last. The landing host's TDM reservation (any scheme) or its
    TDMRep file reserving the page stops the read (no candidate); an unavailable TDMRep file is an outage. doi.org is
    no trusted service: it is crawled like any site with the 5 s `garrulus.crawl.min-delay`, so
    `GARRULUS_CRAWL_HOST_DELAYS=doi.org=1s` is the recommended deploy setting. Robots/opt-out/404/no link are recorded
    as asked; 5xx, I/O and `ROBOTS_UNAVAILABLE` are not (the route counts as down). A spent landing cap ends the route
    for that work without full text (no wait); the work's rechecks come back to it.
  - Tasks: `PDF_STORE_SYNC` (`{}`, daily by `PdfScheduler`, not behind the harvest switch, REPROCESS, key
    `pdf-store-sync:<date>`; admin may enqueue it): moves a stored PDF and its TEI to the tree its work's current licence
    says (`work_pdf.store`; a file several works share is copied until the last row has left) and deletes the CLOSED PDFs,
    rows and TEI of hosts that now carry a TDM reservation (matched by host name against the URL asked and
    `final_url`, whatever the scheme or port); a missing file leaves the row (one INFO line counts moved, copied,
    deleted, missing). `PDF_PENDING` (`{"limit":n}`, default `pending-per-run`, at most 100000; by `PdfScheduler`
    at `pending-cron`, hourly, behind the harvest switch, key `pdf-pending:<date>`, or by admin): fills the queue of
    `PDF_FETCH` tasks that may run now up to `limit` (those that wait for a slow host's turn do not count, so they never
    hold the others back). Only works that `RESOLVE_CONTENT` has been through without a full text, in this order: works not
    of origin `BACKFILL` with a candidate `DOWN`, `CAPPED`, `BUSY` or `STORED` (stored, never read) last tried more than a
    day ago (with `garrulus.zobodat.enabled`: or left `EXCLUDED_HOST` on zobodat.at), the longest first; works with a
    candidate never tried, by id; then the first group's rule for `BACKFILL` works (index V47). A work with a waiting
    `PDF_FETCH` or `PDF_READ` is passed over. Nothing is queued without a GROBID URL or once `backfill-daily-cap` is spent;
    a full store defers it a day; GROBID itself is not asked. A stored PDF that a GROBID version could not read is asked
    again only by `PDF_REGROBID`. **The first catch-up after the deploy only with Markus's go-ahead** (the cron is behind
    the harvest switch, and off on the VM). `PDF_REGROBID`
    (`{"afterId":0,"batch":200}`, admin only): for stored PDFs without TEI of the current GROBID version (and not marked
    unreadable for it; checked on disk without reading the TEI) runs GROBID, stores that TEI (the old one stays; a PDF
    not done within `grobid-timeout` is marked unreadable and the batch goes on) and enqueues `RESOLVE_CONTENT
    {"workId","reprocess":true}` at REPROCESS (key `resolve:regrobid:<workId>:<version>`) for every work holding that
    file; GROBID down defers 30 minutes without an attempt; without a GROBID URL it is a WARN and a no-op.
  - Status: `GET /api/admin/status` reports `pdf`: `stores` (per tree `OPEN`/`CLOSED`: `files` by distinct sha256 and
    `bytes`), `bytesLast30Days` (a file several works share once), `usageToday` (`PDF`, `PDF_BACKFILL`, `PDF_LANDING`
    calls) and `hosts` (the 100 hosts with most candidates in 30 days, `CAPPED` and `BUSY` ones not counted:
    `tried` = every outcome not named here, of these `ok` and `down` = `DOWN`; `forbidden` = `ROBOTS`, `SEARCH_OPT_OUT`,
    `TDM_RESERVED`; `skipped` = `HOST_SKIPPED`, `EXCLUDED_HOST`); the Status page shows them as "PDF store" and "PDF hosts, last 30 days". A closed folder's
    size is the number to watch against `max-store-bytes` (GBIF's NFS, shared: up to 20 TB is agreed, Markus 2026-12-24).
    `scripts/storage-forecast.sql` (reads only) gives PDFs stored and still due and their size by publication period.

## Sampling reads PDFs transiently

`SAMPLE_SOURCE` (`docs/journal-registry.md` "Sampling and score") reads the text of an article of a candidate's HTML route
(ZOBODAT) from its PDF when the site gives no abstract: `GrobidSamplePdfText`, the same rules as the route above, nothing
kept. The PDF is downloaded, read by the local GROBID and dropped: no `work_pdf` or `work_pdf_link` row, no PDF or TEI
file, no `.unreadable` mark, no work. The text is GROBID's abstract when it found one, else the first 3,000 characters of
the body paragraphs, either cut at a word boundary at or below 3,000 characters. Rules: no GROBID (`grobid-url`), `enabled=false`
or a GROBID whose version request fails for good (until restart) reads nothing and the sampling says the journal cannot be
measured (no row stored); a TDMRep file that fails for good skips that article (title only); excluded hosts (zobodat.at only with
`garrulus.zobodat.enabled`, a redirect hop onto one too), TDM reservations, skipped hosts and robots.txt are not asked;
the download counts in `api_usage` `PDF` (or `PDF_HOST:<key>` for a host in `host-daily-caps`) like the route's, and a
spent cap defers the sampling task to the next UTC day; the host's in-flight slot is waited for 3 s, its spacing 3 s or one interval,
busy leaves the article out of the sample; a page instead of a PDF counts as a refusal of the host as in the route; GROBID down defers
the task (30 minutes) before anything is downloaded. The abstract GROBID finds is never shown or kept.
