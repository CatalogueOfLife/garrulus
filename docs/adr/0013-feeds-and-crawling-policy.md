# ADR-0013: Journal feeds as a harvest layer, the crawling policy, the URL identifier

Date: 2026-12-09. Status: accepted.

## Context

M6d phases 1 and 2 (design: `docs/superpowers/specs/2026-12-09-m6d-feeds-and-reach-design.md`; research:
`docs/research/2026-12-09-journals-without-openalex.md`). Garrulus is an alerting site and sees itself as the successor
of uBioRSS. Crossref and OpenAlex arrive a day or more after publication and often without an abstract, and 173
journals of the 2025 new-species list (65 without an ISSN) are reached by no layer. This ADR records what was built and
the rulings made on the way, which override the spec and the plan where they differ. Configuration and endpoints are in
CLAUDE.md and are not repeated here. The dev check is `docs/m6d-dev-check.md`.

Binding constraints: free only (no key), the User-Agent stays `Garrulus/<version> (+https://www.catalogueoflife.org)`,
a refusal is never worked around, `web` makes no outbound request except the route-config DNS check, expand-only
migrations (**V14**, **V15**). Phases 3 to 6 of the spec (PDF route, feed discovery, Zenodo/DataCite/J-STAGE layers,
publisher-wide feeds) are not built.

## Decisions

### Feeds are a harvest layer (reversal of the M6 non-goal)

- The M6 design (`docs/superpowers/specs/2026-11-19-m6-layered-harvesting-design.md`) listed "generic publisher RSS/Atom feeds as a harvest layer" as a non-goal. Markus
  reversed it on 2026-12-09: `FEED` is a full layer, ranked last (`Layer.FEED(5, 5)`), so it fills gaps and never
  overrides Crossref, OpenAlex, Europe PMC, OAI or Magtech.
- **Approach A: items are stored at once and merged later.** Every item becomes a work of layer `FEED` (earliest alert,
  also for journals without DOIs); a later Crossref or OpenAlex record of the same DOI, or an OAI record of the same
  landing page, merges into it and its fields win by rank. Rejected: B (a feed only triggers a Crossref/OpenAlex lookup,
  which loses everything without a DOI and the feed's own abstract) and C (a discovery signal only, too late and too thin
  for alerts). Cost: a thin item is stored as a `TITLE_ONLY` work until richer data arrives.
- Magtech keeps its own layer. Feeds are polled every 3 hours (`garrulus.layers.feed-cron`) with conditional requests;
  one job reads the whole feed, so a poll of an unchanged feed is a 304 and changes nothing.
- A FEED abstract is a JATS abstract with source `FEED` (`abstract_source` has a CHECK constraint that does not list it).
  It ranks below every other JATS source and below plain abstract text, is never kept next to plain text, and is replaced
  by any other source; the abstract top-ups (Europe PMC, Springer, SciELO, CiNii) treat it as no abstract. A teaser (an
  ellipsis or `[…]` at the end) is not an abstract. Decided in the Task 8 review: a feed abstract is a gap filler, and
  `work.fts` must not search a teaser over OpenAlex's text. No migration (rewriting a STORED generated column rewrites the
  whole `work` table).
- Dates: `publicationDate`, `dc:date`, `pubDate`, `published`, `updated`, `prism:coverDate` last. A date more than 7 days
  ahead (Wiley and Taylor & Francis give the issue date) is dropped, so the work is placed by when it was seen and the
  alert window is not poisoned. A known work that has a date gets none from the feed.
- Not articles, skipped: no title, a placeholder title, an item older than `garrulus.first-year`, the categories or titles
  Editorial, News, Announcement, Call for papers, Event, Obituary. Items typed erratum by their category or an erratum
  title keep their type; "Corrections in the genus …" is an article.
- **Identifier-less items are not stored.** A link, a guid URL or a DOI carried by two or more items of one feed (an
  issue page, a Blogger announcement with one DOI) is dropped from those items, because it names no article. An item left
  without any identifier is skipped, counted, and the route's `last_error` reads "<n> items share one link and have no
  DOI: not stored". The spec said such items would be stored without a URL; with no identifier they could not be found
  again and would be stored anew on every poll. Cost: those journals' articles are missing until a per-item key exists
  (later work).
- **Page reads** (`ArticlePages`, one reader shared with Magtech): a new item without a DOI, and a known work with neither
  DOI nor abstract, gets one request to its article page, at most `garrulus.feeds.page-requests-per-run` (50) per job,
  once per work in 180 days (`text_lookup` `FEED_PAGE`), off with `"pages": false`. This corrects the spec ("known items
  never get a page request"): the spec's own "the rest next run" needs it. A page's DOI is dropped when another item of the
  run carries it or when another work of the journal with a different (or no) title key holds it; a PDF link goes only
  into `best_oa_url` and only for an open licence. A page read that meets an outage (5xx, a timeout, an unreadable
  robots.txt) ends the run's page reads (the rest wait for the next poll, which reads the feed unconditionally), and a
  page abstract two or more pages of the run share (a site's tagline in `dc.description`) is dropped from them. Known
  items always get a `FEED` sighting and are written through the normal ranked upsert.
- **Validators** (ETag, Last-Modified in `source_route`) are stored only when no item is left wanting its page, else a 304
  would starve those items. The body is capped at 20 MB.
- **Verification.** `VERIFY_ROUTE` for a `FEED` route: the URL parses as a feed, has at least one item, and, for a journal
  with works, the first 20 items match the journal (at least one, or at least ceil(n/3) when fewer than 20) by DOI, page
  URL (within the journal) or title key. This filters a society's news feed and a publisher-wide feed offered as one
  journal's. A FEED route is ACTIVE at once when its journal is onboarded (the live crons harvest onboarded journals only,
  and the nightly rollout admits 20 routes a night), else VERIFIED, and its one-read onboarding pass onboards the journal.
  BACKFILL of a feed is an empty last page (feeds have no history). Scope `multi` is refused ("publisher-wide feeds come
  later").
- `HARVEST_FEED` is capped at 3 running jobs in the default type limits, so page reads cannot take every worker.

### Crawling policy (`PoliteHttp`, `CrawlPolicy`)

Garrulus read no robots.txt before M6d. Journal sites are small, M6e (HTML adapters) cannot start without a policy, and a
refusal is never worked around.

- **Scope.** Every request to a host that is not a configured service (`HarvestConfig.SERVICE_URLS`) and not in
  `garrulus.http.trusted-hosts`: feeds, homepages, article pages, Magtech sites, `JournalPage`. Exempt: OAI-PMH requests
  (an endpoint is an invitation to harvest, existing OAI routes must not break; they keep their 2 s spacing), the
  configured services and trusted hosts (the whole policy, while the redirect chain stays on them), and the Pensoft
  content channel (a service API; a `*.pensoft.net` journal page or feed is not exempt). A redirect hop is checked as a
  request of its own, so the final host's robots.txt decides.
- **robots.txt** (RFC 9309, crawler-commons, agent token `garrulus`), per scheme, host and port, kept 24 hours in memory
  and in `crawl_host` (V14). 2xx: the rules. 3xx left over and 4xx (also 404): everything allowed. 5xx, 429 or no
  answer: `CrawlRefused` `ROBOTS_UNAVAILABLE`, asked again after one hour.
  - **`ROBOTS_UNAVAILABLE` is an outage, not a refusal.** The spec says "5xx means disallow all for now"; that means do
    not crawl now, not break the route. The task is deferred 30 minutes without an attempt (ADR-0004) and the route is
    left unchanged. Cost: a site whose robots.txt stays down is retried forever; the 24-hour deferral WARN shows it.
  - A disallowed URL is a non-retryable `CrawlRefused` `ROBOTS`; a route meeting it goes BROKEN at once with "robots.txt
    disallows …" (the task ends DONE, its run FAILED). Every layer handler does this (`LayerHarvestHandler`), so a
    Magtech route on a disallowing site breaks like a feed route, without using up its attempts (final review).
- **Spacing.** A `Crawl-delay` is honoured, capped at 60 s. Without one an untrusted host gets at least
  `garrulus.crawl.min-delay` (5 s); `garrulus.crawl.host-delays` lists hosts with another spacing, and a configured
  `garrulus.http.min-interval.<host>` is never lowered.
- **Opt-outs** (Markus, 2026-12-09, confirmed again after the Art. 4 question):
  - `Content-Signal` with `search=no`, in robots.txt (group for `garrulus` or `*`) or a response header, refuses: the
    route goes BROKEN, `source_route.opt_out` reads "search=no", the admin pages show it. Garrulus's use is search and
    indexing of names, so `search=no` is the signal that concerns it.
  - `ai-train=no` and the W3C TDMRep `tdm-reservation: 1` (header or HTML meta) are only recorded (`crawl_host`
    `content_signal`, `tdm_reserved_at`). Metadata and abstracts are still harvested and mined for names ("keep mining
    abstracts in all cases"); only PDFs are never fetched from such a site (phase 3, below).
  - A header's `search=no` holds until the host's robots.txt is read again. A passing `VERIFY_ROUTE` clears `opt_out`:
    the site was read without a refusal (final review).

### The `URL` identifier is a weak, same-journal match

- A new work scheme `URL` ("Web page"): the landing page URL, normalised by `WebUrls` (lower-case scheme and host, default
  port, fragment, tracking parameters `utm_*`, `af`, `rss`, `source=rss`, `ref=rss` and the trailing slash dropped).
  Feed items (link, and a guid that is a different URL) and OAI records whose `dc:identifier` is a landing page carry it;
  Crossref and OpenAlex do not.
- **A `URL` joins two works only inside one journal** (`WorkIdentifierMapper.findWorkIdsInSource`), never joins works with
  different DOIs, and an OAI `dc:identifier` that is an OJS listing page is skipped: a link shared by many articles must
  not merge them. Cost: the same article in two journals' records never merges by URL alone (it merges by DOI).
- **A record with a strong identifier joins a `URL` holder only with the same title** (final review): when the record
  also carries an OAI, MAGTECH, DOI or other non-URL identifier, the URL joins only a work with an equal `TitleKey`, or,
  when neither title has a key (short or generic), an equal clean title apart from case. An OAI `dc:identifier` shared
  by distinct DOI-less articles must not merge them, and such a record is found again by its strong identifier. A record
  whose only identifiers are URLs (a feed item; a link two items share is already dropped) joins the URL's holder
  whatever its title: else a retitled item (a typo fixed) would be a new work without any identifier on every changed
  poll, the URL staying with the first work. Cost: an OAI article retitled between two records with a new OAI id is
  stored twice.
- Not unified: http against https, `www.`, and the case of `%`-escapes.

### Journals without ISSN or OpenAlex id, homepages, ISSNs by hand

- `source.homepage` (V14) with `homepage_set_by` ADMIN. OpenAlex's `homepage_url` is kept in full and DOAJ's fills a gap;
  an admin's value is never overwritten.
- `POST /api/admin/sources` takes `{title, homepage, tier, route}` and creates an ISSN-less journal (origin MANUAL, no
  identity key, never folded by `SourceFold`); onboarding is its route's onboarding pass. `PATCH` takes `homepage`,
  `addIssns`, `removeIssns`.
- **Admin ISSN edits are sticky** (V15 `issns_added_by_admin`, `issns_removed_by_admin`): seeding, identification and
  folds write `(incoming + kept + added) - removed`, so the 14 corrections do not melt away at the next seeding. Found in
  the Task 4 review. In a fold the loser's removed list goes to the survivor without the ISSNs the survivor holds (its
  ISSNs and ISSN-L): the admin judged the loser, not the survivor (final review).

### Decided for phase 3 (spec only, not built)

- PDFs are fetched and always stored, as the true source of everything (Markus), in two trees: `pdf-open` and `pdf-closed`
  (never served, removable at once with `PURGE_CLOSED_PDFS`; kept under DSM Art. 4(2) for re-mining), and never from a
  site with a TDM reservation.
- Storage: GBIF's NFS has room (2 TB confirmed, up to about 5 TB fine, 2026-12-09). `garrulus.content.pdf.max-store-bytes`
  defaults to off (no cap) and the store size is shown on the Status page; raise it with Markus as the store nears 5 TB.

## Consequences

- `web` validates the schema: deploy it with V14 and V15 (indexer first, it migrates).
- A feed that carries the same DOI on many items, or serves a new feed element Garrulus does not read, shows up as a route
  `last_error`, not as a wrong work.
- The FEED layer is part of the coverage check; its contribution (first-found, only-found) is the measure of the timeliness
  goal. The Blogger and WordPress feeds of small journals are the weakest (no DOI, announcements as posts).
- Robots.txt state and the 5 s floor slow a first page-read run: 50 pages at 5 s is over four minutes per job.
- The research's feed routes, the 14 ISSN corrections and the first week's measures are production steps with Markus's
  go-ahead (`docs/m6d-dev-check.md`).
