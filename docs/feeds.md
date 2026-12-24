# Feeds

The feed layer, publisher feeds, site lookup, feed templates and feed discovery (M6d, ADR-0013).

## Feed layer

- Feed layer (M6d, `layer/feed`, ADR-0013): `GARRULUS_LAYERS_FEED_ENABLED` (`garrulus.layers.feed.enabled`, true),
  `GARRULUS_LAYERS_FEED_CRON` (`garrulus.layers.feed-cron`, `0 15 */3 * * *` UTC, behind the harvest switch): one LIVE job
  (`HARVEST_FEED`, at most 3 running, `HARVEST_FEED=3` in the type limits) per ACTIVE `FEED` route of a harvestable journal, and one per ACTIVE publisher feed (below).
  Route config `{"url":"<feed>"}` (`scope` `journal` (default, also blank) or `multi`, a publisher feed, see "Publisher feeds"; `"pages":false` turns the page reads off). One page = the whole
  feed (RSS 0.9x/2.0, RSS 1.0, Atom; `FeedParser`, our own StAX parser; a body over 20 MB is refused), fetched with the
  stored `If-None-Match`/`If-Modified-Since` (`source_route.http_etag`, `http_last_modified`; a 304 changes nothing;
  ONBOARDING sends none; BACKFILL is an empty last page that marks the route backfilled). New validators are stored
  after the works, and only when no item is left wanting its page (else the next poll is unconditional). `FEED` is the
  last layer with `HTML` (`Layer.FEED(5, 5)`, `Layer.HTML(5, 5)`, equal: the later record wins the group): they fill gaps and no other layer's field loses to them.
  - Items: a title is needed; skipped are placeholder titles, items older than `garrulus.first-year`, and categories or
    titles Editorial, News, Announcement, Call for papers, Event, Obituary; items typed erratum keep that type. Dates:
    `publicationDate`, `dc:date`, `pubDate`, `published`, `updated`, `prism:coverDate` last; a date more than 7 days ahead
    is dropped, and a known work that has a date gets none from the feed. DOI from `prism:doi`, a `dc:identifier`, a
    DOI-labelled text ("doi: 10…", `DOI:` and the like) or a DOI link. Identifiers: DOI, and `URL` for the link and a
    guid that is a different URL (relative links resolved against the feed URL or `xml:base`). A link, guid URL or DOI
    carried by two or more items of the feed is dropped from them; an item left without an identifier is not stored
    (it could not be found again and would be stored on every poll).
  - Abstract: the longest of `description`, `content:encoded`, `summary`, `content`, cleaned (`FeedAbstracts`: citation
    lines, link lists and an "Abstract:" prefix removed, italics kept; a teaser ending in an ellipsis or `[…]`, a title
    repeat or fewer than 100 letters is none) and stored as a JATS abstract with `abstract_jats_source` FEED. It is never
    kept next to plain abstract text, is replaced by any other source, and the abstract top-ups (Europe PMC, Springer,
    SciELO, CiNii) treat it as no abstract; a new item without one is `TITLE_ONLY`.
  - Known items (a DOI or a `URL` within the journal; a feed item carries no strong identifier besides its DOI, so a
    DOI-less item joins its URL's holder whatever its title, see the URL bullet): always a FEED sighting, written through the normal ranked upsert
    (an abstract or licence the work lacked is added).
  - Page reads (`ArticlePages`, the reader Magtech shares: `citation_*`, `dc.*`, `prism.*` meta, abstract, date, DOI, a
    PDF link into `best_oa_url` for an open licence only): a new DOI-less item, and a known work with neither DOI nor
    abstract, at most `GARRULUS_FEEDS_PAGE_REQUESTS_PER_RUN` (`garrulus.feeds.page-requests-per-run`, 50) per job, each
    work at most once in 180 days (`text_lookup` `FEED_PAGE`). A page's DOI is dropped when another item of the run
    carries it or another work of the journal with a different (or no) title key holds it. A refused page leaves the item
    stored from the feed alone. A page read that meets an outage (5xx, timeout, unreadable robots.txt) ends the run's
    page reads (the next poll reads the feed again), and a page abstract two or more pages of the run share (a site's
    tagline) is dropped from them.
  - Route state: a feed with no items sets `last_error` "feed has no items" (status unchanged); items that share one link
    and have no DOI are not stored and set "<n> items share one link and have no DOI: not stored" (both survive a 304, a
    200 without them clears them). A non-feed answer (an HTML page) and a crawl refusal (below) mark the route BROKEN;
    `ROBOTS_UNAVAILABLE` defers as an outage, route unchanged.
  - `VERIFY_ROUTE` for FEED: the URL parses as a feed with at least one item and `FeedCheck` (phase 4, below) says it
    belongs: `YES` passes, `NO` fails (also for a journal without works), `NO_EVIDENCE` fails for a journal that has works
    and passes for one without, but only for a route of origin `ADMIN` (or `SEED`): a `REGISTERED` or `DISCOVERED`
    route passes on `YES` alone (R13); else "items do not belong to this journal". A publisher feed (`multiJournal`)
    fails "a publisher feed of several journals" whatever it says of this journal. The route is ACTIVE at once when its
    journal is onboarded, else VERIFIED and its one-read onboarding pass (the rollout) onboards the journal.
  - `FeedCheck` (`layer/feed`, shared by `VERIFY_ROUTE`, the lookup and discovery): with 5 or more works of the journal
    the item rule (of the first 20 items one, or ceil(n/3) of fewer, is a work of it by DOI, `URL` within the
    journal or the title key of one of its 200 newest works by publication date: `YES`/`NO`; when it says no but more than half of the dated sample items are newer than the
    journal's newest work (`WorkMapper.newestPublicationDate`, dates over 7 days ahead left out), a feed of an issue
    Crossref and OpenAlex have not reached, the evidence rule's `YES` passes it); with 1 to 4 works the item rule can say `YES`; else the evidence rule: an item's
    ISSN (`prism:issn`, `prism:eIssn`) is the journal's, or an item's journal name (`prism:publicationName`,
    `dc:source`) or the channel title has the journal's `JournalTitleKey` (a name may be a citation of it: the title
    followed by a digit or one of `; , : . (`) is `YES`; items with other ISSNs or journal names without digits are
    `NO` (a foreign name with digits says nothing); the rest `NO_EVIDENCE`. Two or more journals on two or more items
    each mark a publisher feed (`multiJournal`, phase 6): never recommended by the lookup, never a discovery winner,
    no "Add as feed route" on the admin pages (shown as "publisher feed"; the lookup offers "Add as publisher feed"
    instead, see "Publisher feeds"), and a journal's `VERIFY_ROUTE` fails it.

## Publisher feeds

- Publisher feeds (M6d phase 6, V17, ADR-0013 amendment; `FeedPlacement`, `FeedLayer`): a `FEED` route with
  `{"url":…,"scope":"multi"}` belongs to a publisher, not a journal: `source_route.source_id` is null (nullable since V17;
  CHECK `source_route_publisher_feed`: only `FEED` with `coalesce(config->>'scope','') = 'multi'` may have none; partial
  unique index on the URL for source-less rows, so one publisher feed per URL). Each item is placed (`FeedPlacement`):
  its ISSN (`prism:issn`/`eIssn`, matching a source's ISSN or ISSN-L) first: one harvestable journal → stored, a journal
  known but not followed (CANDIDATE, EXCLUDED, CEASED, inactive, not onboarded) → skipped; several sources hold it:
  exactly one harvestable → stored, two harvestable → ambiguous (skipped), none → not followed; else the journal name's title key, exact, else cited (citation form "Zootaxa 5612 (1): 1–20", cut before
  the volume; the longest cited key a harvestable journal has wins), among harvestable journals only (two journals with
  that one title key → ambiguous); no journal found → unknown
  (a name or an unheld ISSN: recorded in `layer_unmatched_title`, below); no name and no ISSN → unplaceable (skipped).
  A placed item is handled like an item of that journal's own feed (skips, dates, DOIs, abstracts, the DOI-holder rule per
  journal, crawling policy, conditional GET) with one page-read budget per run across all its journals; skip rules run
  before placement, so an editorial or identifier-less item is never a discovery signal. Counts per run (placed, not
  followed, ambiguous, unknown, unplaceable) are one INFO line ("Publisher feed route n: …"), not in `harvest_run`.
  `LayerScheduler` polls an ACTIVE source-less `FEED` route (key `r<routeId>`, empty `sourceIds`); source-less routes of
  other layers are skipped. A run's last page only marks the route ok (`RouteLifecycle.lastPage`: no onboarding, no route
  backfill, no status change). A 304 places nothing, so a journal promoted later gets its publisher-feed items only at the
  next 200 and items gone from the feed by then are lost.
  A journal's route with scope `multi` is BROKEN "a publisher feed belongs to no journal". The coverage check counts the
  stored works under their journals (`work.source_id`); rollout, backfill, folds, seeding and identification only read
  routes by source id and never see a publisher feed. A journal fed only by a publisher feed has no `FEED` route, so it is never a
  `FEED` miss candidate; its works count as `FEED` yield under their journal.
  - `VERIFY_ROUTE` of a publisher feed (same fetch, parse, robots and `search=no` rules as a journal feed; `FeedCheck.multiJournal`
    is not consulted): it passes when one of the first 20 items is placed on a followed journal, and is then ACTIVE at once
    (no onboarding); else BROKEN "no item belongs to a followed journal". Any other scope: "unknown feed scope: <v>".
  - `layer_unmatched_title` (V17): one row per item of an unknown journal (`layer`, `item_key` = its DOI, else its
    normalised link, `title_key`, `journal` = the name cut before its volume (`FeedCheck.citedTitle`), else the ISSN, else the key, `issn`, `first_seen`), so the same item on every
    3-hourly poll counts once; an item of a known journal that is not followed is never recorded.
  - Discovery origin `FEED` (`FeedDiscovery`, `DISCOVER_SOURCES {"origin":"FEED"}`, monthly with the other origins):
    groups the table's rows of the last 12 months by `title_key` (a named item keys on its name, even with an ISSN; an ISSN-only item on the ISSN) and keeps groups of at least
    `garrulus.discovery.feed.min-items` (`GARRULUS_DISCOVERY_FEED_MIN_ITEMS`, 2) items; switch
    `garrulus.discovery.feed.enabled` (`GARRULUS_DISCOVERY_FEED_ENABLED`, true; not the `feeds` of `DISCOVER_FEEDS`). A group
    with any ISSN (`min(issn)`) is offered at once (a journal the registry holds only gets the signal, tier unchanged), a name group goes to
    `discovery_title` and is resolved through Crossref as Plazi's titles are. Signal detail `{"items","lastSeen","example"}`;
    its `lastSeen` is not revival evidence (the revival SQL reads BLR's only; FEED signals come from journals Garrulus did
    not know). Phase 1 also purges rows first seen more than 13 months ago, so the table is purged only when this origin runs
    (harvest switch and `garrulus.discovery.feed.enabled` on).

## Site lookup

- Site lookup (M6d phase 4, ADR-0013 amendment, admin only): `LOOKUP_SITE {"lookupId":n}` (LIVE, key `lookup-site:<n>`)
  reads an address and writes the report to `site_lookup.result` (V16; state QUEUED, RUNNING, DONE, FAILED + `reason`;
  rows purged after 7 days, `garrulus.lookup.purge-cron` `0 50 5 * * *`). No side effects: no candidate, signal, route or
  work. `garrulus.lookup.deadline` (`90s`) ends all steps; crawl delays and a host's Retry-After are never
  shortened (one of them may overrun), and feeds are read in a single exchange (`PoliteHttp.getOnce`: no retries;
  429/5xx = "site unavailable"). It never defers: every failure is the row's `reason` ("robots.txt disallows this page", "the site asks
  not to be searched (search=no)", "site unavailable, try again later", "excluded host", …). Order: read the address
  (`JournalPage`; an address that parses as a feed is the first candidate and its channel link is read as the page) →
  candidates (`FeedCandidates`, at most 6: the address, the page's feed links with the OJS gateway first, the OJS gateway,
  `feed-templates.tsv` rows filled from the page and the matched journals, a WordPress `/feed/`) → fetch and parse →
  match journals (`JournalMatcher`, at most 5, reasons `issn`, `issn-l`, `homepage-host` (only when at most 3 journals
  share the host), `homepage-path` (platform hosts), `route-url`, `title`, `feed-dois`; CEASED and EXCLUDED shown with
  their status; a page that names ISSNs drops a journal with other ISSNs that no ISSN or feed DOI holds) → `FeedCheck` per feed and journal → recommend (feeds that pass for the best match: DOIs, then abstracts,
  then items; never a publisher feed). Report keys: `page`, `matches`, `feeds`, `otherRoutes` (OAI and Magtech hints, never FEED), `notChecked`, `failed`.
  Endpoints: `POST /api/admin/lookups {"url","force"}` (202 `{"id"}`; 400 `{"error"}` when the URL fails
  `RouteConfigCheck.urlProblem`; the same normalised URL within an hour returns that lookup unless `force` or it
  FAILED: a failed lookup is never reused), `GET
  /api/admin/lookups/{id}`, `GET /api/admin/lookups?limit=` (1 to 100, default 20). The Journals page has the lookup as the first tab
  ("Website") of "Add a journal", the result is `/admin/lookups/<id>` ("Waiting in the queue" while QUEUED) with "Add as feed route" (a journal's
  feed), "Add as publisher feed" (a `multiJournal` feed that was read, `POST /api/admin/routes`; once per feed, not per
  matched journal) and the OAI/Magtech/new-journal actions (the existing endpoints).

## Feed templates

- `feed-templates.tsv` (`host<TAB>template<TAB>checked<TAB>note`; host exact, `*.domain` or `*` for `{ojs}` rows;
  placeholders `{issn}`, `{issn_nohyphen}` (each ISSN of the journal, at most 2), `{homepage}`, `{root}`, `{path1}`,
  `{path2}`, `{lastpath}`, `{sub}`, `{ojs}`; a row whose placeholder cannot be filled gives nothing). Rows ship with
  `checked` empty: the lookup uses every row, discovery only checked ones (a live lookup with Markus's go-ahead, then
  the date, `docs/archive/dev-checks/m6d-dev-check.md`).

## Feed discovery

- Feed discovery (M6d phase 4): `DISCOVER_FEEDS {"sourceId":n,"auto":false}` for an active, not CEASED followed journal
  without a PENDING, VERIFIED or ACTIVE `FEED` route (else DONE, nothing fetched): its homepage (read leniently: a 404 or
  non-HTML page still lets the templates run), the page's feed links and the *checked* templates whose host matches the
  homepage's (R15: a journal without a homepage gets no template, so a Wiley journal needs its homepage set or a lookup;
  the lookup still fills ISSN-only rows of any host); the journal is the only match. The winner is the best feed that is `YES` (not a publisher feed) → `FEED`
  route, origin `DISCOVERED`, `verified_at` set, ACTIVE when the journal is onboarded, else VERIFIED. Outcome per journal in
  `source_feed_discovery` (`ROUTE_ADDED`, `NO_FEED`, `NONE_BELONGS`, `UNCONFIRMED` (only `NO_EVIDENCE` feeds, a winner the
  journal already has as a route in any status, or a PAUSED feed route), `REFUSED` (robots, `search=no`, excluded or non-public
  host), `NO_HOMEPAGE`) with the candidates, shown on the journal's page. Deadline 10 minutes, retries kept. Only an outage
  of the homepage defers it (no attempt) and only while the task is under 3 days old, then `NO_FEED`; an outage of a single
  candidate feed is its problem. The routes are re-read before the insert. `DISCOVER_FEEDS_ALL {"afterId":0,"batch":200}`
  (admin; `batch` at most 5000) enqueues `DISCOVER_FEEDS` (`auto` false) for the next batch of followed journals without
  a feed route in id order and continues itself per batch (key `discover-feeds-all:<last id>`) while batches come back
  full, both at the sweep task's own priority (at `BACKGROUND` it runs ahead of a snapshot backfill's `BACKFILL`
  tasks; the `DISCOVER_FEEDS` type limit keeps it to two at a time). An OJS announcement feed link
  (`AnnouncementFeedGatewayPlugin`, the journal's news) is a candidate only as the article feed of the same format. Keys: automatic `discover-feeds:<id>`, the sweep `discover-feeds:<id>:manual`, "Discover now"
  `discover-feeds:<id>:now` (R14: a click never waits behind the sweep's BACKFILL task; a journal may then be discovered
  twice, the second run adding nothing once it has a route). `POST /api/admin/sources/{id}/discover-feeds` (202
  `{"id"}`, LIVE, `auto` false).
  Properties: `garrulus.discovery.feeds.enabled` (env `GARRULUS_DISCOVERY_FEEDS_ENABLED`, **false**) gates only the
  automatic triggers (promotion by the seeding, `ADD_SOURCE` or the admin PATCH, the end of `IDENTIFY_SOURCE` of a followed
  journal, the monthly cron); `garrulus.discovery.feeds.cron` (`0 0 2 2 * *` UTC, also behind the harvest switch) enqueues
  journals without a feed route whose last outcome is older than 90 days (`REFUSED`: 180), at most 5000 per run; a journal with no outcome is
  never due, so switching it on starts no sweep; `garrulus.discovery.feeds.exclude-hosts`
  (`GARRULUS_DISCOVERY_FEEDS_EXCLUDE_HOSTS`, default `zobodat.at`, subdomains included): nothing is fetched from them by
  lookup, discovery, templates or a registration's address (`PAGE_UNREACHABLE`), and a redirect into one is not
  followed, not even one of a site's robots.txt (the request is refused as an excluded host, nothing cached). No deploy or migration enqueues discovery.
