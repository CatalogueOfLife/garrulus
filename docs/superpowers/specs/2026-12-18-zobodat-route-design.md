# The ZOBODAT route (design)

Asked by Markus 2026-12-18, after the call with ZOBODAT (GitHub issue #3; brief: Claude Doc "Garrulus and ZOBODAT").
Depends on `2026-12-18-collections-design.md` (the collection `zobodat`).

## Intent

ZOBODAT (www.zobodat.at) hosts about 1,338 publication series and about 500,000 works, many of them taxonomic series
without DOIs that never reach Garrulus through Crossref or OpenAlex. Garrulus reads them from ZOBODAT: the series, their
volumes since 2000 and one PDF per article, finds names and acts in the PDFs, and groups the series in the collection
"ZOBODAT", which ZOBODAT itself wants to use to search names in its literature.

## What ZOBODAT agreed in the call (Markus, 2026-12-18)

- Garrulus may use and store all ZOBODAT PDFs, as long as Garrulus does not pass them on.
- Snippets around names may be shown.
- One request per second, never more than one at a time.
- No feed, OAI or API exists: the site is crawled. Its structure is simple and its URLs and ids are stable.
- The site is behind Anubis (a JavaScript proof-of-work bot check). An allow-list by IP range is possible, but not
  before 2027 (an external firm runs it). ZOBODAT would welcome Garrulus solving the challenge itself and using the token.
- Not settled: showing abstracts; a written summary for ZOBODAT to confirm. **Nothing in this design runs against
  zobodat.at before that confirmation and Markus's go-ahead** (switch below, default off).

## Goals

- Never more than one request in flight to ZOBODAT, at least 1 s between request starts, for all ZOBODAT traffic
  (pages, PDFs, robots.txt, the Anubis exchange) from every task and thread of the indexer.
- Solve ZOBODAT's Anubis challenge with our own User-Agent and reuse the token, for consented hosts only.
- Know every ZOBODAT series as a journal of the registry (mapped to an existing one or created), with series that have
  no volume since 2000 kept as CEASED, and all of them members of the collection `zobodat`.
- Read volumes since 2000 of the series an admin approves, store their works with a stable ZOBODAT identifier, and run
  their PDFs through the PDF route into names, acts and snippets.
- Choose series by measurement: the existing candidate sampling, extended to read HTML routes and PDF text.

## Non-goals

- Volumes before 2000 (Markus: left out for now). Their volume list is read (years), their articles and PDFs are not.
- OCR of scanned PDFs without a text layer.
- A time window per host (the old brief's "spread over nights" is replaced by "one at a time, 1 s").
- A general multi-journal platform framework beyond what ZOBODAT needs (the per-series route below is the existing
  adapter contract).
- Tags, deep paging, exports (collections spec).

## Anti-goals

- Two requests to ZOBODAT at once, or any request while the switch is off.
- Serving, linking or passing on a ZOBODAT PDF or its full text; showing a ZOBODAT abstract before ZOBODAT agrees.
- Working around any other refusal, or changing the User-Agent: the Anubis exchange is the one consented exception,
  limited to hosts listed for it.

## Approaches

For the platform shape (one site, 1,338 journals), the existing code offered three ways:

1. **One HTML route per series** (chosen, my call; Markus left the how to me): `source_route` layer `HTML`, config
   `{"adapter":"zobodat","series":N}`; the adapter's listing is the series page (all volumes), its issues the volumes,
   its entries the articles. Fits the M6e adapter contract, its per-route state (`html_route`, `html_issue`), VERIFY,
   onboarding and the HTML cron unchanged. The series index itself is a separate job.
2. One platform route without a journal, like publisher feeds (V17: `source_id` NULL under a CHECK, items placed on
   journals): one route for all series, but `HtmlLayer` assumes one journal per route throughout (state, BROKEN, the
   scheduler), so it means reworking the HTML layer.
3. A new `Layer` ZOBODAT with its own harvester: full freedom, but a new layer in merge ranks, protocols and
   configuration, and code the HTML layer already has.

## Design

### 1. Politeness: one at a time, 1 s (indexer, `PoliteHttp`)

- `HostLimiter` spaces only request starts today; add an **in-flight limit per limiter key**, held from before the
  request until the response body is read or the request fails (including retries' waits). Configurable as
  `garrulus.http.max-in-flight` (`host=n,...`), ZOBODAT `zobodat.at=1`. No limit for other hosts unless configured.
- **One limiter key for `zobodat.at` and all its subdomains**, like `*.pensoft.net` today, and every channel on it
  shares that key (no OAI or other channel limiter bypasses it).
- Interval 1 s for that key (`GARRULUS_CRAWL_HOST_DELAYS` gains `zobodat.at=1s`; the CrawlPolicy floor and a
  `Crawl-delay` still raise it, never lower).
- Waiting for the slot counts as waiting, not as a timeout of the request (a PDF that takes 20 s simply holds the slot).
- Workers must not pile up behind the slot (my call; the VM runs up to 10 `RESOLVE_CONTENT` tasks and ZOBODAT works
  spread over about 1,000 journals): the PDF route only tries the slot for a few seconds and otherwise defers the
  candidate (outcome `BUSY`, asked again later like `CAPPED`); HTML harvests (at most 2) and sampling wait for it.

### 2. Anubis (indexer, consented hosts only)

- `garrulus.http.challenge-hosts` (default empty; VM: `zobodat.at`): hosts whose owner has agreed in writing that
  Garrulus answers their bot challenge. For any other host a challenge page stays a refusal, as today.
- A cookie store for those hosts only (the HTTP client keeps no cookies today). The token cookie is reused until it
  expires or is refused; it may be kept in memory only (a restart solves again).
- On a challenge page from a consented host: parse the challenge, compute the proof of work in-process (SHA-256,
  bounded by a time limit), send the answer to Anubis's pass endpoint, keep the cookie, repeat the original request once.
  Every request of this exchange goes through the same limiter and in-flight slot, with our usual User-Agent.
- A challenge we cannot parse or solve (a new Anubis version, another algorithm): a refusal of the host, an admin notice,
  and no retry loop. The HTML route goes BROKEN by its usual rules; the PDF route counts a refusal.
- Built and tested against a local Anubis container of a pinned version (Testcontainers IT), never against zobodat.at.
  The builder checks Anubis's current challenge protocol in its source for that version. Anubis's default policy
  challenges only User-Agents containing "Mozilla", which ours does not: we may never be challenged, or be denied with a
  403 by a rule. The written summary asks ZOBODAT for its Anubis version and policy; until then the IT pins a recent
  version and every unknown answer fails safe into a refusal and an admin notice.
- ADR-0014's "a refusal is never worked around" gets an amendment: the one exception is a host whose owner agreed in
  writing to our answering its challenge, listed in `challenge-hosts`, with our own User-Agent.

### 3. Excluded hosts and the switch

- `garrulus.zobodat.enabled` (`GARRULUS_ZOBODAT_ENABLED`, default `false`): the series job, the adapter, sampling of
  ZOBODAT routes and PDF downloads from zobodat.at run only when it is on.
- `zobodat.at` stays in `garrulus.discovery.feeds.exclude-hosts`: lookup, feed discovery, templates and registrations
  never fetch it, also after the switch is on.
- Found while designing: `PdfRoute` does not consult the excluded hosts today, so a ZOBODAT PDF link arriving from
  OpenAlex, Europe PMC, a feed or a landing page is tried. Fix in this work: `PdfRoute` refuses a link or a redirect hop
  to an excluded host, except zobodat.at while `garrulus.zobodat.enabled` is on (the consent covers every ZOBODAT PDF,
  whatever origin brought the link). Markus chose not to fix this separately beforehand.

### 4. The series index (indexer, task `ZOBODAT_SERIES`)

- Weekly cron (`garrulus.zobodat.series-cron`, behind `garrulus.harvest.enabled` and the switch), BACKGROUND priority,
  also queued by an admin. One task page reads `publikation_series.php`, then continues page by page over the series
  pages (`publikation_series.php?id=N`), a cursor like the other layer jobs.
- Parsed per series: id, title, the free text's `ISSN:` (one or more) and `URL:` where present, the volumes (id, label
  such as `24_5`, year or range such as `2014-2015`, list order kept).
- New table `zobodat_series (series_id PK, title, issns text[], homepage, volumes jsonb, newest_year, oldest_year,
  source_id REFERENCES source, outcome, first_seen, last_seen, last_changed)` (migration V36, after the collections'
  V35). A series that disappears from the index keeps its row (`last_seen` stops).
- **Mapping to a journal**, first rule wins: an ISSN of the series matches a journal (ISSN-L or ISSNs); the series id
  is already mapped; the `JournalTitleKey` of the title matches exactly one journal; else a new journal is created. An
  admin can correct a mapping (admin endpoint, see Admin). Journal merges move `zobodat_series.source_id` to the survivor.
- **New journals** are created directly (the registry's candidate path rejects journals without ISSN or OpenAlex id):
  origin `ZOBODAT` (the origin CHECK gains it, V36), title, ISSNs if any, homepage from `URL:` if any, tier CANDIDATE.
  When the newest volume is before 2000: publication status CEASED, reason UNKNOWN, `last_issue_year` = newest year
  (Markus, 2026-12-18). Series with no volume at all get no journal; their row waits for volumes.
- **Existing journals** are never re-tiered or ceased by this job. When ZOBODAT's newest volume of one is before 2000,
  the admin journal list shows a proposal (a new kind for the existing `proposal=` filter), never applied.
- Every mapped or created journal joins the collection `zobodat` (created by this job if missing, title "ZOBODAT",
  homepage https://www.zobodat.at, description crediting ZOBODAT).
- Every journal with a volume since 2000 gets its route `{"adapter":"zobodat","series":N}` (origin SEED), created
  PENDING. Routes follow the existing lifecycle: verified and harvested only once the journal is followed, active and not
  ceased. **A ZOBODAT route is always onboarded through `ROUTE_BACKFILL` from `garrulus.first-year` (2000)**, also for a
  journal with an OpenAlex id (my call: the PDFs are the point, and the volume–page rule below keeps it from making
  duplicates); `RouteLifecycle` makes this exception for the adapter.
- **New volumes are found by this job**, which reads every series page weekly anyway: it queues a LIVE `HARVEST_HTML`
  only for the routes of followed journals whose series gained a volume. The HTML cron does not visit ZOBODAT routes, and
  the adapter sends no "quiet" notices (my call: no second weekly round of 1,338 requests). A series that stopped after
  2000 (newest volume 2008, say) therefore costs one request a week and stays ACTIVE; it is not ceased.

### 5. The adapter `zobodat` (indexer, `layer/html/sites`)

- Listing: the series page; issues: its volumes, newest first in the page's order, with year (a range takes its last
  year); only volumes from `firstYear` on.
- Entries from the volume page (`li.result`): the ZOBODAT article id (from the `publikation_articles.php?id=N` link),
  authors (the `personen.php` links' texts, in order), year, title, volume label, pages (`p1 - p2`, or one page), PDF
  link (absolute, same host). The article page is never fetched (the volume page holds everything).
- Title: the citation line is "Authors (Year): Title – Series – Volume: pages."; the title is cut from the right by
  removing " – <series> – <volume>: <pages>." with the series and volume known from the page, because titles may contain
  " – " themselves. The whole title text is kept, German and English parallel titles together; no splitting (my call).
- Identifier: a new strong scheme `ZOBODAT` (`IdScheme.define`, digits, link
  `https://www.zobodat.at/publikation_articles.php?id={id}`), so a work keeps its identity across runs and a ZOBODAT
  article that also has a DOI (Linzer biologische Beiträge, Stapfia) folds into the same work by the existing matching
  (DOI, strong ids, then title within the journal). The entry key is that id. The article URL is the work's landing link.
- **Joining works already held** (my call; the builder check showed title matching will rarely work: no DOI on the
  volume page, and ZOBODAT joins German and English titles in one string): `WorkUpsert` gains one more rule after the
  title rule, for entries without DOI: same journal, same year, same volume and same first page (and, when both have
  one, same first-author family name) is the same work. It applies to every layer, not only ZOBODAT (an amendment to
  ADR-0008). A ZOBODAT entry that joins a work only adds its identifier, its landing link and its PDF candidate; the
  work's other fields keep their merge ranks.
- Layer stays `HTML` (no new `Layer`, so merge ranks and the protocol layer table are unchanged).
- Expectations as for other adapters (an issue with entries but no parsable ones fails that issue only).
- Fixtures: the pages Markus saved on 2026-12-18: the series index (1,338 series, one page); series pages of Weevil
  News (ISSN, "Keine Bände gefunden"), Beiträge zur Kenntnis der wilden Seidenspinner (27 volumes, labels like `24_5`,
  years like `2014-2015`) and Carinthia II (160 volumes on two pages; labels like `216_136_1`, titles like "Carinthia
  II 215/135 Teil 2"; `ISSN:` and `URL:` in the header); volume pages of the Seidenspinner (4–5 articles) and of Linzer
  biologische Beiträge 38/2/2006 (48 articles, one page, PDFs like `pdf/LBB_0038_2_1045-1059.pdf`); a citation page.
- **Pagination:** a series page lists at most 100 volumes, newest first, with links `?id=N&volumes_p=2` …; the series
  job and the adapter read further pages only until they meet a volume before 2000 (Carinthia II needs only its first
  page), so `oldest_year` is the oldest year seen, not the series' first. Volume pages of 48 articles were not
  paginated; whether longer ones are is unknown, so the adapter follows a "next" link of the same kind if one appears.
- Some series state an open licence in their header (Linzer biologische Beiträge: CC BY 4.0 from volume 54/1, 2022).
  Not parsed (my call); an admin can record it through the licence values (V34), which would then make those PDFs
  open text under the PDF route's existing rules.
  My call: they go into the test resources only after Markus confirms ZOBODAT does not mind (the repository is public);
  until then tests use trimmed, hand-written HTML of the same structure.

### 6. PDFs

- ZOBODAT PDF links enter the PDF route as candidates of origin `HTML` (as other adapters' do). With no licence the
  PDF route already keeps the PDF and GROBID's TEI in `pdf-closed/`, never served or linked by `web`, and keeps only names,
  acts and snippets from the text: what the consent allows, no change needed.
- A per-host daily cap so ZOBODAT neither eats nor is starved by the shared caps: `garrulus.content.pdf.host-daily-caps`
  (`host=n,...`, VM `zobodat.at=40000`), its own `api_usage` key per host; a host with its own cap does not count against
  `daily-cap`/`backfill-daily-cap`.
- Abstracts: the PDF route must not show an abstract GROBID found in a ZOBODAT PDF until ZOBODAT agrees. The builder
  checks how closed PDFs' abstracts are treated today and adds a per-host "abstracts not shown" rule if they would be
  shown (VM: zobodat.at).
- GROBID throughput is not changed here (hundreds of thousands of PDFs take months on one GROBID; the downloads are not
  lost meanwhile).

### 7. Sampling ZOBODAT series

- `SampleFetcher` (`SAMPLE_SOURCE`) gains an HTML route case: for a journal with a VERIFIED or ACTIVE HTML route (any
  adapter), read the newest issues through its adapter until 5 articles (`ENOUGH`); article text is the abstract if the
  entry has one, else the text of its PDF through GROBID, fetched transiently (not stored, not a work, counted under the
  host's daily cap).
- Comparable with abstract samples (my call; the builder check: a whole PDF passes the score's caps of 8 names per
  article and 0.25 act share almost always): from a PDF the sample uses GROBID's abstract if it found one, else the
  first 3,000 characters of the body, about an abstract's length. So scores and the levels set from samples keep one
  scale.
- The two-year window of `SampleFetcher` does not apply to HTML routes (irregular series): their newest 5 articles count,
  however old, as long as they are from `garrulus.first-year` (2000) on.
- So the nightly candidate sampling (active, not ceased candidates) measures ZOBODAT series like other candidates, and
  the admin approves them from the candidate list (filter `collection=zobodat`), sorted by score.
- PENDING routes of candidates must be verifiable for sampling: VERIFY_ROUTE runs for a candidate's ZOBODAT route
  (one request for the series page and one for the newest volume), not only for followed journals. The builder checks
  the lifecycle and changes it only for this case if needed.

### 8. Admin and public

- Admin journal page of a ZOBODAT journal: its series id with a link to ZOBODAT, the series' volume years, and "Change
  series mapping" (move the series to another journal, or detach it). No separate admin page (my call).
- Public work pages: the identifier `ZOBODAT` with its link is the credit ("Source: ZOBODAT"); the collection page and
  the Attributions page credit ZOBODAT.
- README "Protocols" and `/protocols`: what Garrulus reads from ZOBODAT, at what pace, and the challenge exception.
  README "Configuration": the new variables (`ConfigurationDocTest`). `docs/html-layer.md`, `docs/pdf-route.md`,
  `docs/harvest.md`, `docs/journal-registry.md` updated in the same commits.
- New ADR: the ZOBODAT agreement and this route (conditions, pace, storage, the challenge exception), and the amendment
  to ADR-0014.

### 9. Going live (each step with Markus's go-ahead)

1. ZOBODAT confirms the written summary (including the challenge, the pace and abstracts).
2. Deploy (indexer first: V35, V36), VM env: `GARRULUS_ZOBODAT_ENABLED=true`, `challenge-hosts`, host delay, in-flight
   limit, PDF host cap.
3. Run `ZOBODAT_SERIES` once by hand; check the mapping (new, mapped, ceased) on the admin list.
4. Pilot: follow one series, let its route verify and onboard from 2000, show ZOBODAT the result.
5. Approve further series from the sampled candidates.

## Left to the builder

Class and table column details, the cursor shape of `ZOBODAT_SERIES`, how the in-flight limit is implemented (a
semaphore per limiter key is the obvious way), the Anubis parsing for the pinned version, the proposal kind's name, test
split, and the order of the work.
