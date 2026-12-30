# ADR-0013: Journal feeds as a harvest layer, the crawling policy, the URL identifier

Date: 2026-12-09. Status: accepted.

## Context

M6d phases 1 and 2 (design: `docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md`; research:
`docs/research/2026-12-09-journals-without-openalex.md`). Garrulus is an alerting site and sees itself as the successor
of uBioRSS. Crossref and OpenAlex arrive a day or more after publication and often without an abstract, and 173
journals of the 2025 new-species list (65 without an ISSN) are reached by no layer. This ADR records what was built and
the rulings made on the way, which override the spec and the plan where they differ. Configuration and endpoints are in
`docs/feeds.md` and `docs/harvest.md` and are not repeated here. The dev check is `docs/archive/dev-checks/m6d-dev-check.md`.

Binding constraints: free only (no key), the User-Agent stays `Garrulus/<version> (+https://www.catalogueoflife.org)`,
a refusal is never worked around, `web` makes no outbound request except the route-config DNS check, expand-only
migrations (**V14**, **V15**). Of the spec's phases only phase 3 (PDF route) is not built; phases 4 to 6 (feed discovery, the repository layers,
publisher feeds) are in the amendments below.

## Decisions

### Feeds are a harvest layer (reversal of the M6 non-goal)

- The M6 design (`docs/archive/specs/2026-11-19-m6-layered-harvesting-design.md`) listed "generic publisher RSS/Atom feeds as a harvest layer" as a non-goal. Markus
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
  BACKFILL of a feed is an empty last page (feeds have no history). Scope `multi` was refused here ("publisher-wide feeds come
  later"); since phase 6 it is a publisher feed (see the amendment "phase 6").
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

### Decided for phase 3 (built 2026-12-10, see the last amendment)

- PDFs are fetched and always stored, as the true source of everything (Markus), in two trees: `pdf-open` and `pdf-closed`
  (never served, removable at once by deleting the folder by hand; kept under DSM Art. 4(2) for re-mining), and never from a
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
  go-ahead (`docs/archive/dev-checks/m6d-dev-check.md`).

## Amendment (2026-12-09): phase 4, the site lookup and feed discovery

Built after the decisions above; spec `docs/archive/specs/2026-12-09-m6d-phase4-feed-discovery-design.md`, schema
`V16__site_lookup_and_feed_discovery.sql` (deploy the indexer first, `web` validates it). Configuration, endpoints and
task payloads are in `docs/feeds.md`. What the build settled, where it differs from or adds to the spec:

### The lookup is an indexer task with no side effects

- `web` stores a `site_lookup` row and enqueues `LOOKUP_SITE` (the same normalised address within an hour returns that
  lookup unless forced, but a FAILED lookup is never reused); the indexer reads the site (`JournalPage` for the typed
  address: public hosts, pinned DNS, 2 MB; `PoliteHttp` for feeds). `web` still makes no outbound request apart from
  the route-config DNS check. A lookup writes no candidate, signal, route or work; the admin's click on an action goes
  through the existing route and journal endpoints. Rows older than 7 days are purged daily.
- All steps end at `garrulus.lookup.deadline` (90 s) and crawl delays are never shortened, so a site with a long
  `Crawl-delay` can overrun the deadline by one delay (the feeds left are "not checked: time limit"). **The lookup
  reads every feed in a single exchange** (`PoliteHttp.getOnce`: no retries; a 429 or 5xx is "site unavailable"),
  because an admin is waiting; discovery runs in the background and keeps the retries. A Retry-After (at most 120 s)
  holds the next request to the host, so it can overrun the deadline once, as a `Crawl-delay` can.
- Order (the spec numbers its steps for presentation): read the address, collect the candidates, fetch and parse the
  feeds, match the known journals, decide per feed and journal whether it belongs, recommend. Matching comes after the
  parse because the DOIs of the feed items are one of its reasons. The report's `otherRoutes` lists the OAI and Magtech
  hints only; a page's feed links are under `feeds`.
- **Excluded hosts** (`garrulus.discovery.feeds.exclude-hosts`, default `zobodat.at`, subdomains included): never
  fetched by lookup, discovery, templates or a registration's address (that is `PAGE_UNREACHABLE`), and a redirect of a
  feed or the page into one is not followed (reported "excluded host"), not even a redirect of the site's robots.txt:
  the request it was read for is refused as an excluded host and nothing is cached (the refusal is the caller's, not the
  site's). A candidate on a trusted authority (a configured service, `garrulus.http.trusted-hosts`) other than
  the typed address's own is dropped, so a public page cannot steer the indexer into a local service. Cost: a candidate
  on a trusted host is not shown; only development setups have such.

### `FeedCheck`: one rule for verification, lookup and discovery

- Answers `YES`, `NO` or `NO_EVIDENCE` for a feed and a journal. With 5 or more works the item rule decides (of the
  first 20 items one, or a third of fewer, is a work of the journal by DOI, page URL or title key). With 1 to 4 works
  the item rule can say yes. Otherwise the **evidence rule**: an item's ISSN is the journal's, or an item's journal name
  or the feed's channel title has the journal's `JournalTitleKey`, or the name is a citation of the journal (the title
  followed by a digit or one of `; , : . (`) is `YES`. Items that carry ISSNs, or journal names without digits, none of
  them the journal's, are `NO`; a foreign name with digits (a `dc:source` citation "Other Journal; Vol. 3 No. 1") says
  nothing. The rest is `NO_EVIDENCE`. A feed with two or more journals on two or more items each is a publisher feed
  (`multiJournal`, "items of several journals"): phase 6. It is never recommended by the lookup, never a discovery
  winner, the admin pages offer no "Add as feed route" for it, and `VERIFY_ROUTE` fails it ("a publisher feed of
  several journals") whatever it says of the journal, so a route added by hand cannot pass either.
- `VERIFY_ROUTE` passes `YES`, fails `NO` (also for a journal without works: items with foreign ISSNs or journal names
  are no feed of it), and fails `NO_EVIDENCE` when the journal has works, so a news feed of a journal with 1 to 4 works
  cannot pass. `NO_EVIDENCE` passes for a journal without works, as before phase 4, but only for a route an admin added
  (or a seeded one): a route of origin `REGISTERED` or `DISCOVERED` passes on `YES` alone, since nobody has looked at
  such a hint yet (R13). Cost: a newly registered journal's real feed whose items carry no ISSN waits until the journal
  has works, or until an admin activates it. An admin who knows better sets the route ACTIVE by hand.

### Discovery adds a route only with evidence

- `DISCOVER_FEEDS` reads the journal's homepage (a homepage that cannot be read for good, a 404 or no HTML, still lets
  the templates be tried), collects the page's feed links and the **checked** templates, and chooses among feeds that
  are `YES` (not publisher feeds): most DOIs, then abstracts, then items. The route is `FEED`, origin `DISCOVERED`,
  `verified_at` set, ACTIVE when the journal is onboarded, else VERIFIED. A feed with `NO_EVIDENCE` is never added
  (`UNCONFIRMED`: a society's news feed on a WordPress homepage), the admin decides on the journal's page.
- The outcome is kept in `source_feed_discovery` (`ROUTE_ADDED`, `NO_FEED`, `NONE_BELONGS`, `UNCONFIRMED`, `REFUSED`,
  `NO_HOMEPAGE`) with the candidates, and shown on the journal's page with "Discover now".
- **Never overriding an admin:** a winner whose URL the journal already has as a route in any status adds nothing and
  records `UNCONFIRMED`; a `PAUSED` feed route blocks any discovered route (the admin who paused it decides that
  journal's feeds); the routes are read again right before the insert, since the fetches take minutes. Cost: the label
  "unconfirmed" also covers a feed the admin knows, and a journal with a paused feed gets no new one until the admin acts.
- **Outages:** only an outage of the homepage itself defers the task (no attempt used). An outage of one candidate feed
  is recorded as its problem and the outcome stands (a template URL answering 5xx for good would otherwise defer the task
  for ever). A homepage outage defers only while the task is younger than 3 days; then the outcome is `NO_FEED`, since
  across about 2,000 journals a dead or bot-walled site would be asked every 30 minutes for ever. Cost: a site down for
  3 days or more waits 90 days for the monthly run, or a manual "Discover now".
- **Switch off by default.** `garrulus.discovery.feeds.enabled` (env `GARRULUS_DISCOVERY_FEEDS_ENABLED`, false) gates only
  the automatic triggers (a promotion by the seeding, `ADD_SOURCE` or the admin PATCH, the end of `IDENTIFY_SOURCE` for
  a followed journal, the monthly cron). The seeding also triggers for a newly seeded CORE/BROAD journal (a promotion),
  not for re-seeds of followed ones. A `DISCOVER_FEEDS` or `DISCOVER_FEEDS_ALL` an admin enqueues runs regardless. No
  deploy or migration enqueues discovery, and a journal without any outcome is not due for the monthly cron, so
  switching it on never starts the sweep by itself.
- **Dedup keys:** automatic tasks `discover-feeds:<id>`; the sweep `discover-feeds:<id>:manual`, so an automatic task
  waiting in the queue (it does nothing while the switch is off) never swallows an admin's run; "Discover now"
  `discover-feeds:<id>:now`, so a click never waits behind the sweep's queued BACKFILL task (R14; a journal may then be
  discovered twice, the second run adding nothing once it has a feed route). `DISCOVER_FEEDS_ALL` takes `batch` journals
  (at most 5000) per task and continues itself with the key `discover-feeds-all:<last id>`; the monthly cron enqueues
  at most 5000 journals per run. `DISCOVER_FEEDS=2` joins the type limits.

### Templates, search, hints and the measure

- `feed-templates.tsv` rows ship with `checked` empty. The lookup uses every row, discovery only checked ones; a row
  is checked by a live lookup with Markus's go-ahead and gets its date (dev check). In the lookup Wiley is filled by ISSN
  and needs no homepage. **Discovery** uses a fixed-host row only when the journal's homepage host matches it, and a
  journal without a homepage gets no template at all (R15): otherwise every homepage-less journal would cost one or two
  blind requests to Wiley and the like. Cost: a homepage-less Wiley journal needs a lookup or an admin-set homepage.
  There is no electronic/print ISSN distinction, so a row is tried with each of the journal's ISSNs (at
  most 2).
- The Journals page search also finds a journal by homepage host and by a route's `url`, `base` or `site`
  (`SiteQuery`). On a shared platform host the homepage path, not the host, is the reason (in the lookup too: the
  host counts only when at most 3 journals share it).
- A registration by URL adds the page's feed link as a `FEED` route hint (PENDING, verified at the promotion, nothing
  fetched at registration); registrations carry a list of hints. The hint is only a feed on the page's own host (case
  and `www.` ignored), never on an excluded host or a trusted authority (R12), and never a WordPress `/feed/` or
  `?feed=` query feed: the hint is fetched after the promotion with no other filter. Cost: a journal's feed on a
  publisher platform's host is added by hand or found by discovery. A page without an ISSN is still `NO_ISSN_FOUND`: an
  admin reaches such a site through the lookup.
- `feed_lead` (one row per coverage check): over the LIVE works first seen in the 28 days up to its day, the median and
  90th percentile of the hours `FEED` saw a work before Crossref or OpenAlex did, and `only_feed`, the works only `FEED`
  found 14 days after their first sighting. The Status page shows the newest row.

### Consequences

- Discovery makes up to 7 fetches per followed journal (the homepage and at most 6 feeds) within the crawl delays: about
  2,216 journals take some days at `DISCOVER_FEEDS=2`. A journal's feed that is down when its turn comes waits for the
  monthly run.
- A server whose `GARRULUS_INDEXER_TYPE_LIMITS` is set explicitly must add `DISCOVER_FEEDS=2` itself.
- The phase-4 production steps (live checks of the template rows, the first lookups, five journals by hand, switching
  discovery on, the sweep) are in `docs/archive/dev-checks/m6d-dev-check.md`, each with Markus's go-ahead. zobodat.at stays excluded until
  the call of 2026-12-18.

## Amendment (2026-12-09): phase 5, the Zenodo, DataCite and J-STAGE layers and the OAI `sourceFilter`

Built after phase 4; spec section "Repository layers", live API facts in `docs/research/2026-12-09-repository-apis.md`
(every endpoint was checked on 2026-12-09). No migration: layers, work schemes and JATS sources are text columns
without CHECKs. Configuration and endpoints are in `docs/repository-layers.md`; the seed rows are the end of
`indexer/src/main/resources/routes-seed.tsv`. This amendment records what the build settled where it differs from the
spec and the plan, and what the layers do not do.

### Three layers, ranked by what they are

- `ZENODO` (a journal that publishes on Zenodo), `DATACITE` (a journal whose DOIs DataCite registers) and `JSTAGE`
  (J-STAGE, Japan) are harvest layers like the others: one route per journal, a LIVE job per ACTIVE route (crons
  `0 30 5`, `0 45 5` and `0 0 6 * * *` UTC behind the harvest and layer switches), the onboarding pass and backfill of
  every route, the rollout for a new one. Ranks (lower wins; the table and the merge rules are in
  `docs/merge-ranks.md`, which `MergeRanksDocTest` checks): `DATACITE(2, 3)`, `JSTAGE(3, 2)`, `ZENODO(4, 4)`; `FEED`
  stays last. Their JATS abstract sources (`ZENODO`, `DATACITE`, `JSTAGE`) rank like any non-Crossref source.
- Work ids: `ZENODO` (a record id) and `JSTAGE` (`<cdjournal>/<vol>/<no>/<article code>`) are new schemes; DataCite
  records carry their DOI only. A work in BLR and in a Zenodo route joins by DOI.
- The APIs' base URLs are configured services (no robots.txt, no crawl delay); Zenodo is spaced 2 s (30 anonymous
  requests a minute). Only J-STAGE's article pages (`www.jstage.jst.go.jp`) are journal-site fetches under the crawling
  policy. No PDF is fetched anywhere in this phase (J-STAGE's robots.txt disallows `_pdf` anyway).
- `web` makes no outbound request for these configs: they hold no URL, so there is nothing to resolve.

### Route configs and verification (`VERIFY_ROUTE`)

- **Zenodo**: `{"community":"zoonova"}`, `{"journalTitle":"Basteria"}` or both (an AND). Zenodo ignores an unknown
  `communities=` and answers all 8 million records, so the layer never uses that parameter: a community is read through
  `/api/communities/<id>/records`, and verification fails an unknown one ("does not exist", the 404) before any records
  query. A `journalTitle` route keeps only records whose `custom_fields["journal:journal"].title` has the route title's
  `JournalTitleKey` or cites it (the title followed by a digit or one of `; , : . (`), because the title query is a phrase
  match that also finds other journals ("International Journal of Biodiversity and Conservation") and Plazi treatments;
  a route title is the title as found on Zenodo, not the registry title. Verification of a title route looks at the
  newest 25 hits and passes when one is the journal's. Cost: 25 newer records of other journals on that first page fail a
  route that is fine; the admin sets it ACTIVE. Zenodo pages no further than 10,000 results: a window that reaches 9,000
  records is cut by day (position `<page>@<day>`, as BLR does), so a backfill reads a whole journal. Records are article
  records only (`type=publication&subtype=article`); the description (HTML) becomes the abstract through
  `FeedAbstracts.toJats`, and Plazi's citation line ("Name (2022): Title. Faunitaxys 10 (60): 1-8, DOI: …") is no
  abstract (the work is `TITLE_ONLY`). The DOI is the publisher's own when Zenodo holds one, else a related DOI of the
  same article, else Zenodo's.
- **DataCite**: `{"prefix":"10.48716"}` or `{"client":"shf.croaa"}` (exactly one), optional `urlHost` (a prefix shared
  by several journals, e.g. 10.83318 of the Czech Entomological Society: only records whose landing page is on that
  host or a subdomain), `types` (`resourceTypeGeneral` values kept; default `JournalArticle` and `Text`, Faunitaxys'
  DOIs are `Text`) and `query`. Cursor paging reads the DOIs updated in the job's window; there is no 10,000 limit.
  Verification reads the first page (1,000 records for a route with `urlHost`) and passes when one record is kept.
  A cursor that does not move forward ends the job as the last page with a WARN (a repeat of the cursor just sent would
  be dropped as a duplicate of the running task and leave the run RUNNING for good; one that goes back would loop). Cost:
  a cursor stop ends the job normally, so a BACKFILL counts it as done.
- **J-STAGE**: `{"cdjournal":"venus"}`. The WebAPI answers errors with HTTP 200 and `<status>ERR_001</status>`, and
  ERR_001 means "no hits" for an unknown code and for a known journal in a year without articles. Verification asks for
  one entry of any year: ERR_001 fails the route "unknown J-STAGE journal code". A harvest page of a year-limited window
  that answers ERR_001 makes one all-years probe: entries there mean the page is empty and last (the job is DONE, every
  January's LIVE run would otherwise break the route); none means BROKEN (non-retryable). Any other error status fails
  the task like any error. The API has no abstract: an entry whose work is not stored, or is stored without an abstract,
  gets one article-page read (`citation_*` and `abstract` meta, never `description`), at most
  `garrulus.jstage.page-requests-per-run` (50) per job in LIVE and ONBOARDING; a BACKFILL job reads every entry of an API
  page that wants its page (the budget is per API page there, about 8 minutes of a task at the 5 s crawl delay; the page
  is the only abstract source of these journals, so a history without it would stay abstract-less; a 3,000-article
  journal takes about 4 hours of BACKFILL-priority page reads, at most 2 jobs at once). Each work is read once in 180
  days (`text_lookup` `JSTAGE_PAGE`). The page
  address is built from the article id on `garrulus.jstage.page-base-url`, never taken from the API. A refused or
  unreadable page stores the entry from the API alone; an outage ends the job's page reads and is not remembered. The
  Japanese title is stored `ORIGINAL` only when the page declares the article Japanese (`citation_language` `ja`),
  else `PARALLEL`: J-STAGE gives English articles a Japanese title too, and an ORIGINAL title is language evidence.
  `HARVEST_JSTAGE=2` joins the default type limits (a job may spend minutes on one host's crawl delay); a server that
  sets `GARRULUS_INDEXER_TYPE_LIMITS` itself must add it.
- **J-STAGE's terms** (WebAPI use, attribution, commercial use) are not verified: the research could not reach the page.
  Markus checks them before the layer is used in production (dev check, phase 5).

### OAI `sourceFilter`

- A route of a repository that holds several journals without sets (natuurtijdschriften.nl: Cainozoic Research,
  Gorteria) carries `"sourceFilter"`, a Java regular expression found with `find()` (case-insensitive) in each
  `dc:source`; a record without `dc:source` is dropped. With it the route's `issns` are no filter (those records carry
  none; they only name the journal), a rule the first plan text left open. It needs `prefix` `oai_dc` (JATS records have
  no `dc:source`); a pattern that does not compile, or a combination with prefix `jats`, fails `VERIFY_ROUTE` and the
  harvest at once, never by dropping everything. The admin forms check the pattern too. Cost: no regex time limit (the
  input is the admin's).

### Limits

- A new Zenodo version of a record that has only a Zenodo DOI has an id and DOI of its own and may create a second
  work; versions of published articles are rare. Not merged.
- A Zenodo journal-title or J-STAGE page read can be wrong only in the ways above; the coverage monitor sees the layers
  like any other (`layer_health`, misses).
- The seed rows are the research's routes (OAI 8, Zenodo 11, DataCite 4, J-STAGE 6, feeds 6) for journals found by ISSN.
  Journals Garrulus lacks, and the five without an ISSN, are added by `scripts/m6d-research-journals.sh`, run once by
  Markus after the deploy (dev check). `SeedRoutesFileTest` holds every row to the indexer's own route rules.

## Amendment (2026-12-10): phase 6, publisher feeds

Built after phase 5; spec section "Feed layer", "Where a `multi` feed lives" (`docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md`),
schema `V17__publisher_feeds.sql` (deploy the indexer first, `web` validates it). Configuration, endpoints and task
payloads are in `docs/feeds.md` ("Publisher feeds"). What the build settled, where it differs from or adds to the spec:

### A route without a journal

- A publisher's all-journals feed is a `FEED` route with `"scope":"multi"` and no journal: `source_route.source_id` is
  nullable, and the CHECK `source_route_publisher_feed` allows that only for `FEED` with scope `multi`. It reads
  `coalesce(config->>'scope','') = 'multi'`: with the bare `config->>'scope' = 'multi'` a source-less `FEED` route without
  a scope would give NULL, which a CHECK accepts. `UNIQUE (source_id, layer, config)` is no uniqueness for source-less rows
  (NULLs differ), so a partial unique index on `config->>'url'` where `source_id IS NULL` holds one publisher feed per URL;
  the admin 409 also looks across both kinds (a journal's route and a publisher feed cannot read one URL).
- `Long` unboxes into every `long` parameter, so the compiler did not point at the readers of `SourceRoute.sourceId()`.
  Every reader was audited by hand: the scheduler polls a source-less route only for `FEED`, `RouteLifecycle.lastPage` stops
  after marking the route ok (no onboarding, no route backfill), and rollout, backfill, seeding, identification, folds, the
  Europe PMC probe and dormancy start from a source id or inner-join `source` and never see one. Tests pin the rollout,
  the backfill and the coverage check.
- `source.origin` gains `FEED` (the CHECK is replaced in V17); no other table needed a change (`discovery_title` and
  `source_signal` have no origin CHECK).

### Placement: an item finds its journal

`FeedPlacement` decides per item, in this order, among the harvestable journals (active, onboarded CORE/BROAD, not CEASED):

1. **ISSN** (`prism:issn`, `prism:eIssn`; a source's ISSNs or ISSN-L). One source: placed when it is harvestable, else
   known but not followed. Several sources hold them: exactly one harvestable among them is placed; two or more
   harvestable ones are ambiguous; none harvestable is known but not followed (the lowest source id). An ISSN decides
   even when the name names another journal.
2. **Journal name**: its `JournalTitleKey` exact, else the name as a citation of a journal (`FeedCheck.citedTitleKeys`:
   "Zootaxa 5612 (1): 1–20" places on Zootaxa). Of the cited keys that a harvestable journal has, the longest key wins
   ("Raffles Bulletin of Zoology. Supplement 38: 1" is the Supplement journal, not the Bulletin it starts with); only
   two or more journals at that longest key are ambiguous.
3. **Nothing found**: the item is *unknown* when it has a name (the name cut before its volume, `FeedCheck.citedTitle`, so
   the key does not differ per article) or an ISSN no source holds (then the ISSN is the key); else *unplaceable*.

Only placed items are stored. An item of a known journal that is not followed (CANDIDATE, EXCLUDED, CEASED, inactive, not
onboarded) is skipped and never a discovery signal: Garrulus already decided about that journal. Ambiguous and
unplaceable items are skipped. All are counted (one INFO line per run; `harvest_run` has no field for them). The skip
rules of a journal feed (placeholder title, category, too old, no identifier) run before placement. The cost: a journal
that is promoted later gets its items from the next 200 answer only (a 304 places nothing), and items gone from the feed
by then are lost; the journal's own routes and the backfills are the way to its history. The citation cut is the continuation rule of `FeedCheck`
narrowed to a position where a volume starts (a digit or `(` after spaces, or one of `; , : .` followed by a digit or
`(`), so "J. Nat. Hist. 5: 3" keeps "J. Nat. Hist"; a digit inside a title ("Journal of 3D Printing") still cuts early.

### Harvest, verification, the unmatched table

- The scheduler polls an ACTIVE publisher feed like a journal's (key `r<routeId>`, every 3 hours, conditional GET). A placed
  item is stored exactly as the journal's own feed would store it (ranked upsert, FEED sightings, abstracts, page reads
  within `garrulus.feeds.page-requests-per-run`, the crawling policy), with one page budget for the whole feed. A journal's
  route that says `multi` is BROKEN "a publisher feed belongs to no journal".
- `VERIFY_ROUTE` of a publisher feed takes the first 20 items: one placed on a followed journal passes it, and the route
  is ACTIVE at once (a publisher feed has no journal to onboard, so the PENDING → VERIFIED → onboarding pass of a journal
  route does not apply); none: BROKEN "no item belongs to a followed journal" (one reason for unknown and not followed
  alike). `FeedCheck.multiJournal` is not consulted: several journals are what it is for. The shared checks (robots,
  `search=no`, `ROBOTS_UNAVAILABLE` defers) are those of a journal feed. A scope other than `journal` and `multi` fails
  "unknown feed scope: <value>"; a blank scope is `journal` in the indexer and in `RouteConfigCheck`.
- `layer_unmatched_title` has one row per item of an unknown journal (key: its DOI, else its normalised link; `title_key`,
  `journal` = the name cut before its volume (`FeedCheck.citedTitle`), else the ISSN, else the key; `issn`, `first_seen`), because the feed is polled eight times a day and a count per sighting would count every
  item eight times. BLR's `layer_unmatched` is per DOI in the same way. Rows older than 13 months are purged, by the
  discovery run only.

### Discovery origin `FEED`

`DISCOVER_SOURCES {"origin":"FEED"}` groups the rows of the last 12 months by `title_key` (an item that names its journal keys on the name, even with an ISSN;
an item with only an ISSN keys on the ISSN), and offers groups of at
least `garrulus.discovery.feed.min-items` (2) items. A group is an ISSN group when any of its rows carries an ISSN (`min(issn)`); it is offered at once; a journal the registry already holds
only gets the signal (the registry folds on the ISSN). A name group goes to `discovery_title` and through Crossref as
Plazi's and COL's titles do. Offers are not identity evidence (as BLR and COL references). Detail
`{"items","lastSeen","example"}`. The origin is in `DiscoveryScheduler`'s monthly list, behind the harvest switch and
`garrulus.discovery.feed.enabled` (true). Decision: its `lastSeen` is no revival evidence for a CEASED journal, since the
table only holds journals Garrulus did not know, and a ceased journal is known.

### Admin

`POST /api/admin/routes` (add a publisher feed), `PATCH /api/admin/routes/{routeId}` and `POST
/api/admin/routes/{routeId}/verify` (any route by id) are new; the per-source endpoints answer 404 for a publisher feed and
`POST /sources/{id}/routes` answers 400 for scope `multi`. The Routes tab lists a publisher feed as "publisher feed" and has
"Add a publisher feed"; a site lookup that reads a publisher feed offers "Add as publisher feed" (once per feed). A 409 names
the route that holds the URL.

### Consequences and limits

- A publisher feed is only as good as its items' ISSNs or journal names; an item with neither is skipped, and a name
  that is not the journal's title key (a translated or abbreviated name) is unknown, not placed. Verification fails a
  feed whose first 20 items name no followed journal even when later ones do.
- `layer_unmatched_title` is purged only when the `FEED` discovery runs; with the harvest switch or the origin off it grows
  by one row per distinct unknown item.
- A journal whose items sometimes carry only an ISSN and sometimes a name forms two groups (the ISSN's key and the name's key)
  and is offered twice, `min-items` each; both offers carry signal key "" and the later detail overwrites the earlier.
- A journal fed only by a publisher feed has no `FEED` route of its own, so the coverage check never counts it as a `FEED`
  miss candidate; its works count as `FEED` yield under their journal.
- No ZOBODAT route is added by this phase; zobodat.at stays excluded.

## Amendment (2026-12-10): phase 3, the PDF content route

Built after the decisions above; schema `V20__pdf_route.sql` (deploy the indexer first, `web` validates it). Configuration,
tasks and the Status section are in `docs/pdf-route.md`. What the build settled:

### Candidates come from every route, not from one field

- Every layer writes the PDF links it sees into `work_pdf_link` in the same transaction as the work (OpenAlex locations,
  Crossref `link[]`, OAI identifiers and relations, Europe PMC, feeds, a page's `citation_pdf_url`, Magtech, Zenodo files,
  DataCite content URLs), each with its origin, licence and a repository flag; V20 seeded the old `best_oa_url` that is a
  PDF. The route ranks them (open licence, repository copy, the rest, the landing fallback last) and records an outcome per
  URL, so a failure is remembered for 30 days and the per-host outcomes show on the Status page.
- The by-DOI Europe PMC probe adds none (its cached answer has no link list; the layer is the source), and a snapshot
  backfill writes candidates only for the works it inserts. Both cost some PDFs, not correctness.

### The route sits after every structured route

- `PdfRoute` is `@Order(5)`: after OAI JATS, Pensoft, Europe PMC, PMC and the paid OpenAlex TEI, before the institutional
  route. Cost of this order: some OpenAlex content spend on a work that also had a free PDF (capped by the existing budget).
- An outage (GROBID down, every host down, store full) defers only a reprocess, as for the other non-last-resort routes; a
  live work resolves at abstract level and returns through the daily `PDF_PENDING` (its stored, unconverted PDF or its
  `DOWN` candidates, a day later) or the 7/30/90-day rechecks (review fixes below; before them `PDF_PENDING` was manual
  and only saw untried candidates).

### The landing fallback is for live works with no candidate

- A LIVE work (not `BACKFILL`) with a DOI and no candidate at all gets its DOI resolved and its landing page read for
  `citation_pdf_url`, once in 180 days, capped per day. A work whose links all failed does not try it; the backfilled
  millions never do. doi.org and the landing page are crawled like any site (robots.txt, the 5 s floor, TDM and
  `search=no`), not exempted; its base URL is configurable so tests use WireMock. The measure that decides whether the
  fallback should reach the backfill is its found rate per host after a month (dev check).

### Two trees, TEI kept, GROBID only on purpose

- `pdf-open` (open licence) and `pdf-closed` (never read by `web`) hold the PDF and, next to it, GROBID's TEI named for the
  GROBID version; the open tree only when the link's licence (else the work's) and the work's are both open, for the
  file's life (`PDF_STORE_SYNC` follows later licence changes and deletes closed PDFs of hosts that gained a TDM
  reservation; review fixes below).
- A stored PDF is never downloaded again; its TEI is used before GROBID; GROBID reads a stored PDF only when it has no TEI,
  and a new GROBID version re-runs nothing by itself. `PDF_REGROBID` is the only re-run, and goes through `RESOLVE_CONTENT`
  (`reprocess`), which compares document hashes and enqueues `FIND_NAMES` only when the text changed. Cost: reprocessed
  works keep the text of the older GROBID until it is run.
- Removing all closed PDFs is deleting the `pdf-closed` folder by hand (no purge task: nothing to build, nothing to get
  wrong). A missing closed file is never an error and never a reason to fetch again: the work keeps its TEI-derived names.
  An open file that is gone is a repair and is fetched again.

### The crawling policy for PDFs

- PDF downloads and landing pages obey robots.txt, `search=no` and the 5 s floor; a TDM reservation (recorded for the host
  in any scheme, read from the origin's TDMRep file, or first seen on the PDF answer, where the bytes are discarded) means
  the host (or the reserved URL) is never asked, nor a redirect hop onto it. Hosts that
  refuse (401, 403, 429, an HTML page, since 2026-12-29 also a 400) `host-refusals` times in a row are skipped for 30 days.
- **Configured service hosts** (Zenodo, Europe PMC, PMC, ...) stay exempt from the crawling policy for PDFs, as they are for
  everything (they are open repositories with their own APIs); their TDM header is therefore not read. A reservation first
  seen on a middle redirect hop is not observed either (`PoliteHttp` returns only the last answer); known hops are blocked.
- PDFs are large: `max-bytes` replaces the global response cap for that request, so check the indexer's `-Xmx` against
  `RESOLVE_CONTENT=10` downloads of 100 MB before the GBIF deploy.

### Admin

- The Status page shows the files and bytes of both trees, the growth in 30 days, today's downloads and landing reads, and
  per host the candidates tried, `OK` and refused over 30 days; `max-store-bytes` stays off until the store nears 5 TB.

### Review fixes (2026-12-10, V21)

The final review of phase 3 changed these decisions; schema `V21__pdf_route_fixes.sql`.

- **TDMRep file.** Before the first PDF or landing request to an origin the route reads `/.well-known/tdmrep.json`
  (`TdmRep`): once a day per origin, in memory and in `crawl_host` (`tdmrep_status`, `tdmrep_body`, `tdmrep_fetched_at`),
  through `PoliteHttp` under the crawling policy, at most 64 KB. W3C TDMRep semantics: the first rule whose `location`
  matches the decoded path and query decides (`*` any characters, a final `$` the end, case-sensitive), `tdm-reservation`
  1 reserves, another value than 0 or 1 is unset. A file whose first rule reserves every path (`/`, `/*`, `*`, `/*$`,
  `*$`) marks the host reserved, so `PDF_STORE_SYNC` deletes its closed PDFs; a file reserving some paths only stops the
  matching URLs. A 404, another 4xx, an unparseable or too large file, robots.txt or `search=no` refusing it, a refused
  redirect or an unknown host mean no reservation; 5xx, 429, no answer, a file not complete within 60 s (`garrulus.http.tdmrep-timeout`) and an unreadable robots.txt make
  that candidate `DOWN` (kept an hour in memory, never stored). Configured and trusted service hosts are not asked, as for the crawling
  policy.
- **A reservation is the host's.** A TDM reservation recorded for any origin of a host name holds for every scheme and
  port of that host, on every redirect hop; the sweep matches host names against the URL asked and the URL that served the
  PDF (`work_pdf.final_url`, new in V21).
- **Deadlines.** A download must be complete, headers and body, within `download-timeout` (5m): the JDK client's request
  timeout ends with the headers, so a dripping body held a worker for good. Past it the exchange is cancelled and the
  candidate is `DOWN`, no refusal. GROBID not done with a PDF within `grobid-timeout` (5m) marks that PDF unreadable for the
  version (`UNREADABLE`) instead of deferring the task for ever; only a refused connection, other I/O failures, 503 and a
  failing `/api/version` are outages, and an interrupt is an outage that never marks a PDF. Cost: an I/O failure of
  GROBID on one PDF is still an outage, so a PDF that crashes GROBID's connection keeps deferring its task.
- **GROBID first.** The route asks GROBID's version before any download or landing read, so GROBID down fetches nothing (the version is cached an hour, but a refused or lost conversion forgets it at once).
  A downloaded PDF is `STORED` until converted (`OK`); GROBID going down in between leaves it stored and a later run
  converts the stored copy.
- **Two caps, no wait.** `daily-cap` (api_usage `PDF`) is for works not of origin `BACKFILL`, `backfill-daily-cap`
  (`PDF_BACKFILL`, 5000) for backfill works, so a backfill never spends the live downloads. A spent cap marks the
  candidate `CAPPED` and the task goes on without the PDF (it no longer waits until 00:05 UTC); a spent landing cap ends
  the route for that work. `PDF_PENDING` is now daily (`pending-cron`, 06:40 UTC, behind the harvest switch, at most
  `pending-per-run` = 2000 works, `freeOnly`): untried candidates, `DOWN` or `CAPPED` ones tried more than a day ago,
  and stored PDFs GROBID never converted (no TEI, no unreadable mark for the current version; a disk check), live works
  first; no continuation.
- **Both licences.** The open tree holds a PDF only when the licence it was fetched under and the work's are both open (a
  CC BY link of a work whose licence is NC or unknown stays closed); the full text is given under the fetch licence only
  then, else under the work's (or none). The sync applies the same rule.
- **Smaller ones.** A copy between the trees keeps the modification time; a work merge deletes the younger's CLOSED row
  whose file was removed by hand (and its candidate) instead of moving it onto the survivor, where it would stop every
  PDF fetch; the Status page counts a shared file's bytes once and splits the hosts' outcomes into tried (a request or
  robots.txt read), ok, refused (robots.txt, `search=no`) and skipped (TDM reservations, skipped hosts), and shows today's
  `PDF_BACKFILL` downloads.

## Amendment (2026-12-30): the PDFs of the history are fetched and read apart

Agreed with Markus on 2026-12-30, for the history and the catch-up only. How it works: `docs/pdf-route.md`, "The history:
downloading and reading apart".

- **Why.** `RESOLVE_CONTENT` downloaded the PDF and waited for GROBID before it stored the article. On garrulus.app, in the
  hours of a day when its 10,000 PDFs of the history were read, a content task took 2.1 s on average instead of 0.7 to 0.9 s
  and about 17,000 articles went through an hour instead of 30,000 to 40,000: a fifth of the tasks (those over 3 s,
  as a PDF needs) used 86% of the workers' time. And one number, downloads a day, had to protect both the sites and GROBID.
- **Decided.** `PDF_FETCH` downloads and stores, `PDF_READ` converts, `RESOLVE_CONTENT` of the history does neither. New
  articles keep the one-step route: their alerts are sent once, with the names of the full text.
- **`PDF_PENDING` feeds the downloads, `RESOLVE_CONTENT` does not.** A download task per article of the history would wait
  in the millions behind the daily cap; instead the queue is filled every hour from `work_pdf_link`, which knows what was
  never tried. Consequence: without its cron (off on garrulus.app until Markus's go-ahead) no PDF of the history is fetched.
- **Cost.** A work with a PDF is named twice, first from its abstract, and is in the search with its abstract's names until
  then. The institutional route, should it ever be on, is not asked while a work of the history has a PDF to fetch, and
  not by itself once all of them have failed.
- **GROBID elsewhere.** `PDF_READ` only needs the PDF store and a GROBID URL that answers now and then: a faster machine that
  is not always on can work through what is stored. A URL of its own for the history is not built.
