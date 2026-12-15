# M6d phase 4: feed discovery and the admin site lookup — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Admins find a journal's feeds (and whether Garrulus knows the journal) by pasting any address, and Garrulus
discovers the feeds of followed journals by itself when switched on.

**Architecture:** One engine in the indexer reads a site (`PageFacts`), collects candidate feeds (page links, OJS
gateway, publisher templates, WordPress guess), checks them (`FeedCheck`, cut out of `VerifyRouteHandler`) and matches
known journals. `LOOKUP_SITE` runs it for an admin's address and stores a report in `site_lookup`, which `web` serves
and the admin page polls; `DISCOVER_FEEDS` runs it for one followed journal and adds a `FEED` route only with
evidence. The coverage check gains the feed lead measure.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), WireMock + Testcontainers ITs, React/Mantine +
vitest/msw.

**Spec:** `docs/archive/specs/2026-12-09-m6d-phase4-feed-discovery-design.md` (wins for phase 4), on top of
`docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md` and ADR-0013.

## Global Constraints

- One migration `V16__site_lookup_and_feed_discovery.sql`; never edit earlier ones. `web` validates the schema.
- `web` makes no outbound request except `RouteConfigCheck`'s DNS check; every site fetch is in the indexer, through
  `PoliteHttp` (crawling policy) or `JournalPage` (the typed address: pinned DNS, public hosts, 2 MB).
- A lookup has no side effects on the registry: no candidate, signal, route or work is written by `LOOKUP_SITE`.
- Crawl delays are never shortened for a lookup; `LOOKUP_SITE` deadline `garrulus.lookup.deadline` (90s).
- `garrulus.discovery.feeds.enabled` (env `GARRULUS_DISCOVERY_FEEDS_ENABLED`) defaults to **false** and gates only the
  automatic triggers; admin-enqueued `DISCOVER_FEEDS` / `DISCOVER_FEEDS_ALL` run regardless. No deploy or migration
  enqueues discovery.
- `garrulus.discovery.feeds.exclude-hosts` default `zobodat.at`: nothing is fetched from these hosts (subdomains
  included) by lookup, discovery or templates.
- Template rows ship with `checked` empty; discovery uses only checked rows, the lookup uses all.
- Free services only, no keys. Test fixtures synthetic (real text only from CC BY sources).
- Commits: conventional style as in `git log`, never mentioning Claude, no trailers.

## Review Focus

1. An address that redirects to another host (http→https, `www.`, a moved journal): the final host's public and robots
   checks apply and the report shows the final URL. Test in Task 5 (`redirectedAddressReportsFinalUrl`).
2. Feed links written relative or with entities (`href="/feed?x=1&amp;y=2"`, `xml:base`-free OJS links): resolved
   against the page and unescaped. Test in Task 3 (`relativeAndEscapedFeedLinksResolved`).
3. A slow site (Crawl-delay 30): the lookup ends DONE within the deadline with the rest "not checked: time limit",
   never stays RUNNING. Test in Task 5 (`deadlineLeavesRestNotChecked`).
4. A double click: the same address within an hour gives the same lookup id; `force` gives a new one. Test in Task 6
   (`sameUrlWithinAnHourReusesLookup`).
5. A feed route an admin paused or that went BROKEN: discovery never adds that URL again, nor a second feed route.
   Test in Task 7 (`existingRouteOfAnyStatusIsNeverReAdded`).

---

### Task 1: Admin search by site

**Files:**
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/source/SiteQuery.java`
- Modify: `store/.../source/AdminSourceQuery.java` (+ `@Nullable SiteQuery site`), `SourceMapper.xml` (`adminWhere`),
  `web/.../api/AdminSourceController.java` (`list`: `site = SiteQuery.of(q)`),
  `frontend/src/pages/admin/AdminJournalsPage.tsx` (search placeholder "Title, ISSN, OpenAlex id, homepage or route URL")
- Test: `store/src/test/.../source/SiteQueryTest.java`, `SourceMapperIT.java` (or the admin-list IT that exists),
  `web/src/test/.../api/AdminSourceControllerIT.java`

**Interfaces (produces):**
- `record SiteQuery(String host, String prefix, boolean root)`; `static @Nullable SiteQuery of(@Nullable String q)`:
  q with `http://`/`https://`, or a bare token containing a dot and no space; `host` lower case without `www.`;
  `prefix` = host + path, lower case, no scheme, no `www.`, no query/fragment, no trailing slash; `root` = no path.
  Null for anything else (a plain title search stays as it is).
- SQL normalisation used on both sides: `regexp_replace(lower(rtrim(x, '/')), '^https?://(www\.)?', '')`.
  Match: homepage prefix equals `prefix`, or (root) homepage host equals `host`, or (not root) one starts with the
  other plus `/`; or a route of the journal whose `config->>'url'`, `'base'` or `'site'` normalised equals `prefix` or
  (root) starts with `prefix || '/'`.

- [ ] Step 1: failing tests — `SiteQueryTest` (`https://WWW.Example.org/Journal/` → host `example.org`, prefix
  `example.org/journal`, root false; `example.org` → root true; `Bulletin of Examples` → null; `a.b c` → null);
  IT `searchFindsJournalByHomepageHostPathAndRouteUrl` (homepage `https://www.ex.org/j1`, another `https://ex.org/j2`,
  a FEED route `https://feeds.ex.org/j1.rss`: `q=ex.org` → both, `q=https://ex.org/j1/issue/5` → j1 only,
  `q=feeds.ex.org/j1.rss` → j1, `q=Bulletin` unchanged title match).
- [ ] Step 2: `$TMPDIR/m.sh -pl store,web -am verify -Dtest=SiteQueryTest -Dit.test='SourceMapperIT,AdminSourceControllerIT' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] Step 3: implement.
- [ ] Step 4: same → PASS; `cd frontend && npm test -- AdminJournalsPage` → PASS.
- [ ] Step 5: commit `feat: admin journal search by homepage and route URL`.

### Task 2: Schema V16 and its mappers

**Files:**
- Create: `store/src/main/resources/db/migration/V16__site_lookup_and_feed_discovery.sql`,
  `store/.../lookup/SiteLookup.java`, `SiteLookupMapper.java/.xml`, `store/.../feed/FeedDiscovery.java`,
  `FeedDiscoveryMapper.java/.xml`, `store/.../feed/FeedLead.java`, `FeedLeadMapper.java/.xml`
- Modify: `store/.../work/WorkMapper.java/.xml` (`countWorksUpTo`, `sourcesByDois`)
- Test: `SiteLookupMapperIT`, `FeedDiscoveryMapperIT`, `FeedLeadMapperIT` (store), `web` `SchemaCheckIT`

V16: `site_lookup (id bigserial PRIMARY KEY, url text NOT NULL, url_norm text NOT NULL, requested_by bigint, created
timestamptz NOT NULL DEFAULT now(), started timestamptz, finished timestamptz, state text NOT NULL DEFAULT 'QUEUED'
CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED')), reason text, result jsonb)` + index `(url_norm, created)`;
`source_feed_discovery (source_id bigint PRIMARY KEY REFERENCES source ON DELETE CASCADE, run_at timestamptz NOT NULL,
outcome text NOT NULL CHECK (outcome IN ('ROUTE_ADDED','NO_FEED','NONE_BELONGS','UNCONFIRMED','REFUSED','NO_HOMEPAGE')),
candidates jsonb NOT NULL DEFAULT '[]')`; `feed_lead (day date PRIMARY KEY, works integer NOT NULL, median_hours
double precision, p90_hours double precision, only_feed integer NOT NULL)`. A fold moves nothing (the loser's discovery
row goes with it by cascade).

**Interfaces (produces):**
- `record SiteLookup(long id, String url, String urlNorm, @Nullable Long requestedBy, Instant created, @Nullable Instant started, @Nullable Instant finished, String state, @Nullable String reason, @Nullable String resultJson)`.
- `SiteLookupMapper`: `long create(@Param("url") String url, @Param("urlNorm") String urlNorm, @Param("requestedBy") @Nullable Long by)`
  (returns the id), `@Nullable Long recent(String urlNorm, Instant since)` (newest id, any state but FAILED),
  `@Nullable SiteLookup get(long id)`, `List<SiteLookup> newest(int limit)`, `int start(long id, Instant at)`,
  `int finish(long id, String state, @Nullable String reason, @Nullable String resultJson, Instant at)`,
  `int purgeBefore(Instant cutoff)`.
- `record FeedDiscovery(long sourceId, Instant runAt, String outcome, String candidatesJson)`;
  `FeedDiscoveryMapper`: `int upsert(long sourceId, Instant runAt, String outcome, String candidatesJson)`,
  `@Nullable FeedDiscovery get(long sourceId)`, `List<Long> followedWithoutFeedRoute(long afterId, int limit)`
  (active, CORE/BROAD, not CEASED, no `FEED` route in PENDING/VERIFIED/ACTIVE, id > afterId, id order),
  `List<Long> dueForMonthly(Instant retryBefore, Instant refusedBefore, int limit)` (the same set, only journals that
  have a row: REFUSED older than `refusedBefore`, the other non-`ROUTE_ADDED` outcomes older than `retryBefore`).
- `record FeedLead(LocalDate day, int works, @Nullable Double medianHours, @Nullable Double p90Hours, int onlyFeed)`;
  `FeedLeadMapper`: `@Nullable FeedLead compute(LocalDate day)` (works of origin LIVE with `first_seen_at` in
  `[day-27, day+1)`; `f` = their FEED sighting, `o` = the earliest CROSSREF/OPENALEX sighting; `works` = count with
  `f < o`, median and p90 of `(o - f)` in hours over those; `only_feed` = count with `f` and no `o` and
  `f < day+1 - 14 days`), `int upsert(FeedLead l)`, `@Nullable FeedLead newest()`.
- `WorkMapper`: `int countWorksUpTo(long sourceId, int cap)` (count capped at `cap`), `List<Map<String,Object>> sourcesByDois(List<String> dois)`
  (`source_id`, `n`: works with those DOIs per journal).

- [ ] Step 1: failing ITs — `createRecentGetFinishPurge`, `recentIgnoresFailedAndOlder`; `upsertAndDue`
  (`followedWithoutFeedRoute` excludes a journal with a PENDING, VERIFIED or ACTIVE feed route and keeps one whose
  only feed route is PAUSED or BROKEN: Task 7 then refuses to re-add that URL), `dueForMonthlyIgnoresJournalsWithoutRow`;
  `computeLeadOverWindow` (three works: FEED 5 h before OpenAlex, FEED 30 h before Crossref, FEED-only 20 days ago →
  works 2, median 17.5, only_feed 1; a FEED-only work 3 days old not counted); `countWorksUpTo`, `sourcesByDois`.
- [ ] Step 2: `$TMPDIR/m.sh -pl store -am verify -Dit.test='SiteLookupMapperIT,FeedDiscoveryMapperIT,FeedLeadMapperIT,WorkMapperIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] Step 3: migration, records, mappers.
- [ ] Step 4: same → PASS; `$TMPDIR/m.sh -pl web -am verify -Dit.test=SchemaCheckIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] Step 5: commit `feat(store): site lookups, feed discovery outcomes and feed lead (V16)`.

### Task 3: Page facts

**Files:**
- Create: `indexer/.../registry/PageFacts.java`
- Modify: `indexer/.../registry/RegistrationResolver.java` (its page rules move into `PageFacts`; behaviour unchanged)
- Test: `indexer/src/test/.../registry/PageFactsTest.java` (synthetic pages under `src/test/resources/pages/`);
  `RegistrationResolverTest` unchanged and green

**Interfaces (produces):**
- `enum SiteKind { OJS, MAGTECH, BLOGGER, WORDPRESS, OTHER }`;
  `record PageFacts(URI page, @Nullable String title, List<String> issns, SiteKind kind, @Nullable String ojsBase, List<URI> feedLinks, List<RouteHint> hints)`;
  `static PageFacts read(URI page, String html)`: today's registration rules for ISSNs (metas, text, Magtech path) and
  title; kind from the generator meta (OJS, WordPress, Blogger) or the Magtech rules; `ojsBase` as today's
  `ojsJournal`; `feedLinks` = `<link rel="alternate">` with type `application/rss+xml`, `application/atom+xml` or
  `application/rdf+xml`, resolved against the page, entities unescaped, deduplicated by `WebUrls.normalise`, the OJS
  gateway `…/rss` link first, then page order; `hints` = today's MAGTECH and OAI hints (FEED comes in Task 8).
  Same scanning limits as today (`PageMarkup`: 512 KB, 2 s budget).

- [ ] Step 1: failing tests — `ojsPageGivesBaseOaiHintAndGatewayFirst`, `wordpressKindAndFeedLinks`,
  `bloggerKind`, `magtechKindAndIssnFromPath`, `relativeAndEscapedFeedLinksResolved` (review focus 2),
  `nonFeedAlternatesIgnored` (`hreflang` alternates, `type="text/html"`).
- [ ] Step 2: `$TMPDIR/m.sh -pl indexer -am test -Dtest='PageFactsTest,RegistrationResolverTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] Step 3: implement; `RegistrationResolver` calls `PageFacts.read` and builds its `Resolution` from it.
- [ ] Step 4: same → PASS.
- [ ] Step 5: commit `refactor(indexer): page facts shared by registration and site lookup`.

### Task 4: Feed check and publisher templates

**Files:**
- Create: `indexer/.../layer/feed/FeedCheck.java`, `indexer/.../layer/feed/FeedTemplates.java`,
  `indexer/src/main/resources/feed-templates.tsv`
- Modify: `indexer/.../route/VerifyRouteHandler.java` (`feed()` uses `FeedCheck`; `belongs` moves)
- Test: `FeedCheckTest` (unit, stub mappers), `FeedTemplatesTest`, `VerifyRouteHandlerIT` unchanged and green

**Interfaces (produces):**
- `enum Belongs { YES, NO, NO_EVIDENCE }`;
  `record Result(URI url, Feed.Kind kind, int items, double doiShare, double abstractShare, @Nullable LocalDate newest, Map<Long, Belongs> belongs, boolean multiJournal)`;
  `FeedCheck(WorkMapper works, WorkIdentifierMapper identifiers)`;
  `static Feed read(PoliteHttp http, URI url)` (`FeedFetch` + `FeedParser`; `CrawlRefused`, `HttpProblem`,
  `NotAFeedException` propagate); `Belongs belongs(Feed feed, Source journal)`;
  `Result summarise(URI url, Feed feed, List<Source> journals)`.
- `belongs` rule: works = `countWorksUpTo(id, 5)`. With 5: today's item rule (first 20 items; ≥1 match, or ≥ ceil(n/3)
  when fewer than 20) → YES or NO. With 1–4: item rule YES, else the evidence rule. With 0: the evidence rule.
  Evidence rule: an item ISSN equal to one of the journal's ISSNs, or an item `journal` or the feed title with the
  journal's `JournalTitleKey` → YES; items carrying ISSNs or journal names, none of them the journal's → NO; else
  NO_EVIDENCE. `multiJournal`: at least two distinct journal names (by `JournalTitleKey`) or ISSNs, each on 2 or more
  items. `VerifyRouteHandler.feed()`: NO → "items do not belong to this journal"; YES and NO_EVIDENCE pass (an admin
  added it).
- `record Candidate(URI url, String template, boolean checked)`; `FeedTemplates` loads the TSV (columns `host`,
  `template`, `checked`, `note`; `#` comments); `List<Candidate> expand(URI homepage, List<String> issns, @Nullable String ojsBase, boolean checkedOnly)`.
  Host: exact, `*.domain` (subdomains and the domain), or `*` (any host; only for rows that need `{ojs}`).
  Placeholders `{issn}`, `{issn_nohyphen}` (each ISSN in turn, at most 2), `{homepage}`, `{path1}`, `{path2}`,
  `{lastpath}`, `{sub}`, `{ojs}`; a row with a placeholder it cannot fill gives nothing. Start rows per the spec
  section 3 (Wiley, Taylor & Francis, MDPI, Pensoft, OJS gateway, Eco-Vector, Sinaweb, Blogger), all `checked` empty;
  concrete forms from `docs/research/2026-12-09-*.md` where given, else the spec's.

- [ ] Step 1: failing tests — `FeedCheckTest`: `fiveWorksUseItemMatch`, `fewWorksFallBackToEvidence`,
  `noWorksIssnEvidenceIsYes`, `foreignIssnsAreNo`, `nothingToGoOnIsNoEvidence`, `publisherFeedIsMultiJournal`,
  `sharesAndNewestComputed`; `FeedTemplatesTest`: `wileyFilledPerIssnAtMostTwo`, `tandfCodeFromTocPath`,
  `mdpiSlugFromJournalPath`, `ojsRowNeedsOjsBase`, `unfillableRowGivesNothing`, `checkedOnlyFilters`.
- [ ] Step 2: `$TMPDIR/m.sh -pl indexer -am test -Dtest='FeedCheckTest,FeedTemplatesTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] Step 3: implement; move the item rule out of `VerifyRouteHandler`.
- [ ] Step 4: same, plus `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=VerifyRouteHandlerIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] Step 5: commit `feat(indexer): feed check with evidence, publisher feed templates`.

### Task 5: The site lookup in the indexer

**Files:**
- Create: `indexer/.../lookup/SiteLookupService.java`, `indexer/.../lookup/JournalMatcher.java`,
  `indexer/.../lookup/FeedCandidates.java`, `indexer/.../lookup/LookupReport.java`,
  `indexer/.../lookup/LookupSiteHandler.java`, `indexer/.../lookup/ExcludedHosts.java`
- Modify: `indexer/src/main/resources/application.yml` (`garrulus.lookup.deadline: 90s`,
  `garrulus.discovery.feeds.exclude-hosts: ${GARRULUS_DISCOVERY_FEEDS_EXCLUDE_HOSTS:zobodat.at}`), the source route
  mapper (`List<Long> sourceIdsByRouteUrl(List<String> prefixes)`, normalised as in Task 1)
- Test: `indexer/src/test/.../lookup/SiteLookupIT.java` (WireMock, a site with page, feeds, robots.txt; DB),
  `JournalMatcherTest`, `FeedCandidatesTest`

**Interfaces:**
- Consumes: Task 2 mappers, `PageFacts`, `FeedCheck`, `FeedTemplates`, `JournalPage`, `PoliteHttp`.
- Produces:
  - `ExcludedHosts.excluded(URI)` (host or a subdomain of a listed host).
  - `FeedCandidates.collect(PageFacts facts, @Nullable URI addressFeed, List<Source> journals, FeedTemplates t, boolean checkedOnly) -> List<FeedTemplates.Candidate>`:
    order address-if-feed, page links, OJS gateway (`{ojs}/gateway/plugin/WebFeedGatewayPlugin/rss`), templates (from
    the page's host and ISSNs and each journal's homepage and ISSNs), WordPress `/feed/` (kind WORDPRESS only);
    deduplicated by `WebUrls.normalise`, excluded hosts dropped, at most 6.
  - `JournalMatcher.match(PageFacts facts, URI address, List<URI> feeds, Map<URI, Feed> parsed) -> List<Match>`,
    `record Match(Source source, List<String> reasons, int doiHits)`: reasons `issn`, `issn-l`, `homepage-host`
    (only when `listByHomepageHost` gives at most 3 journals), `homepage-path` (else: homepage and address one a prefix
    of the other), `route-url`, `title` (exact case-insensitive title, or `JournalTitleKey` equal for a journal found
    by another reason), `feed-dois`; at most 5, by number of reasons then `doiHits`.
  - `SiteLookupService.run(String address, Instant deadline) -> LookupReport` and
    `SiteLookupService.discover(Source journal, Instant deadline) -> LookupReport` (Task 7; homepage only, the journal
    as the only match, checked templates only).
  - `record LookupReport(Page page, List<MatchView> matches, List<FeedView> feeds, List<RouteHint> otherRoutes, List<String> notChecked, @Nullable String failed)`
    serialised as the spec's `result` (`page`: finalUrl, title, issns, kind; `feeds`: url, origin
    `page|gateway|template|guess|address`, format, items, doiShare, abstractShare, newest, belongs per journal id,
    multiJournal, problem, recommended).
  - `LookupSiteHandler` type `LOOKUP_SITE`, payload `{"lookupId":n}`: `start`, run, `finish` DONE or FAILED; any
    exception, outage included, ends FAILED with a reason (never deferred: the admin waits); a rerun of the same task
    overwrites. Daily purge `@Scheduled(cron = "${garrulus.lookup.purge-cron:0 50 5 * * *}", zone = "UTC")` deletes
    rows older than 7 days.
- Rules: the typed address through `JournalPage.fetch` (it checks crawling); a body that parses as a feed makes the
  address the first candidate and its channel link the page; FAILED reasons "robots.txt disallows this page", "the
  site asks not to be searched (search=no)", "site unavailable, try again later", "excluded host", the page's own
  reasons; per feed a refusal or error becomes its `problem`; recommended = the passing feed (belongs YES for the best
  match, else parses) with the highest doiShare, then abstractShare, then items; `notChecked` lists what the deadline
  left ("not checked: time limit").

- [ ] Step 1: failing tests — `ojsSiteReportsJournalFeedsAndOai` (a CORE journal by ISSN; RSS 1.0 gateway recommended,
  Atom second, OAI hint), `noKnownJournalStillChecksFeeds`, `sharedPlatformHostMatchesByPath` (4 journals on one
  host), `feedDoisMatchJournal`, `addressIsAFeed`, `robotsDisallowFails`, `excludedHostFails` (no request made),
  `redirectedAddressReportsFinalUrl` (review focus 1), `deadlineLeavesRestNotChecked` (review focus 3: a fake clock
  or a 1 s deadline with a 2 s stub delay), `writesNothingToRegistry` (row counts of source, source_signal,
  source_route, work unchanged), `purgeDeletesOlderThanSevenDays`.
- [ ] Step 2: `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=SiteLookupIT -Dtest='JournalMatcherTest,FeedCandidatesTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] Step 3: implement.
- [ ] Step 4: same → PASS.
- [ ] Step 5: commit `feat(indexer): site lookup: journals, feeds and routes of an address`.

### Task 6: Lookup endpoints and page

**Files:**
- Create: `web/.../api/AdminLookupController.java`, `frontend/src/pages/admin/AdminLookupPage.tsx`,
  `frontend/src/pages/admin/LookupBox.tsx`
- Modify: `frontend/src/api.ts` (`createLookup`, `getLookup`, `listLookups`, types), `frontend/src/routes.tsx`
  (`/admin/lookups/:id`), `frontend/src/pages/admin/AdminJournalsPage.tsx` (the box and "recent lookups"; the "New
  journal from this site" prefill of "Add a journal"), no `openapi.yaml` change (it lists public paths only)
- Test: `web/src/test/.../api/AdminLookupControllerIT.java`, `frontend/src/pages/admin/AdminLookupPage.test.tsx`

**Interfaces:**
- `POST /api/admin/lookups` `{"url","force"}` → 202 `{"id"}`; 400 with `RouteConfigCheck.urlProblem`'s reason;
  `url_norm` = `WebUrls.normalise`; reuse `recent(urlNorm, now-1h)` unless `force`; enqueue `LOOKUP_SITE
  {"lookupId":n}` LIVE, key `lookup-site:<n>`. `requested_by` = the admin session's account id, null for the token.
- `GET /api/admin/lookups/{id}` → `{"id","url","state","reason","created","finished","result"}` (`result` as JSON, not a
  string); 404 unknown. `GET /api/admin/lookups?limit=20` (at most 100) → newest, each with the best match's title.
- Page: polls every 1 s while QUEUED/RUNNING, gives up after 3 minutes with "still running, reload later"; renders
  the spec's sketch; actions call `addAdminRoute(id, 'FEED', {url})`, `addAdminRoute(id, 'OAI'|'MAGTECH', cfg)` and
  open "Add a journal" prefilled (ISSN form when the page has an ISSN no journal holds, else "No ISSN" with title,
  homepage and the recommended feed); "Add as feed route" disabled when the match already has that route.

- [ ] Step 1: failing tests — IT `createQueuesLookupSiteTask`, `privateAddressIs400`, `sameUrlWithinAnHourReusesLookup`
  (review focus 4; `force` gives a new id), `getReturnsResultAsJson`, `listNewestFirst`, `notAdminIs404`; frontend
  `pollsUntilDoneAndShowsMatchesAndFeeds`, `addFeedRoutePostsToMatchedJournal`, `newJournalPrefillsNoIssnForm`,
  `failedLookupShowsReason`.
- [ ] Step 2: `$TMPDIR/m.sh -pl web -am verify -Dit.test=AdminLookupControllerIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`, `cd frontend && npm test -- AdminLookupPage` → FAIL.
- [ ] Step 3: implement.
- [ ] Step 4: same → PASS; `cd frontend && npm run build` → PASS.
- [ ] Step 5: commit `feat: admin site lookup endpoints and page`.

### Task 7: `DISCOVER_FEEDS`

**Files:**
- Create: `indexer/.../lookup/DiscoverFeedsHandler.java`, `indexer/.../lookup/DiscoverFeedsAllHandler.java`,
  `indexer/.../lookup/FeedDiscoveryScheduler.java`
- Modify: `indexer/.../source/SourceSeeder.java` (`verifyPendingRoutes` also enqueues `DISCOVER_FEEDS` with `auto`),
  `indexer/.../registry/IdentifySourceHandler.java` (at the end, for a followed journal, `auto`),
  `web/.../api/AdminSourceController.java` (a promotion enqueues `DISCOVER_FEEDS` with `auto`; the detail view gains
  `feedDiscovery`: runAt, outcome, candidates), `frontend/src/pages/admin/AdminJournalPage.tsx` ("Feed discovery"
  section: last run, outcome, candidates with "Add as feed route", a "Discover now" button posting the task),
  `indexer/src/main/resources/application.yml` (`garrulus.discovery.feeds.enabled: ${GARRULUS_DISCOVERY_FEEDS_ENABLED:false}`,
  `garrulus.discovery.feeds.cron: ${GARRULUS_DISCOVERY_FEEDS_CRON:0 0 2 2 * *}`, type limits default gains
  `DISCOVER_FEEDS=2`)
- Test: `indexer/src/test/.../lookup/DiscoverFeedsIT.java`, `FeedDiscoverySchedulerTest`, `AdminSourceControllerIT`,
  `AdminJournalPage.test.tsx`

**Interfaces:**
- `DISCOVER_FEEDS {"sourceId":n,"auto":false}` at BACKFILL, key `discover-feeds:<n>`; with `auto` true and the switch
  off → DONE without a fetch (INFO). Skips (DONE, no fetch) a journal not active, not CORE/BROAD, CEASED, or with a
  FEED route in PENDING/VERIFIED/ACTIVE. Runs `SiteLookupService.discover`; no homepage and no checked template that
  fills from its ISSNs → `NO_HOMEPAGE`. Outcome: a candidate with `Belongs.YES` → the best (doiShare, abstractShare,
  items) becomes a FEED route via `insertIfAbsent` (origin `DISCOVERED`, `verified_at` now, status ACTIVE when the
  journal is onboarded, else VERIFIED) → `ROUTE_ADDED`; no route when a route of that URL exists in any status
  (review focus 5); only NO_EVIDENCE → `UNCONFIRMED`; only NO → `NONE_BELONGS`; no parsable candidate → `NO_FEED`;
  the homepage refused (robots, search=no) → `REFUSED`. ROBOTS_UNAVAILABLE and outages defer (as layer tasks do).
  Always `FeedDiscoveryMapper.upsert` with the candidates.
- `DISCOVER_FEEDS_ALL {"afterId":0,"batch":200}` (admin only): enqueues `DISCOVER_FEEDS` (`auto` false) for
  `followedWithoutFeedRoute(afterId, batch)`, then itself for the next batch at BACKFILL.
- `FeedDiscoveryScheduler`: `@Scheduled(cron = "${garrulus.discovery.feeds.cron:0 0 2 2 * *}", zone = "UTC")`,
  `@SchedulerLock(name = "discover-feeds")`, behind `garrulus.harvest.enabled` and the switch; enqueues `DISCOVER_FEEDS`
  (`auto` true) for `dueForMonthly(now-90d, now-180d, 5000)`.
- `POST /api/admin/sources/{id}/discover-feeds` → 202, enqueues `DISCOVER_FEEDS` (`auto` false) at LIVE.

- [ ] Step 1: failing tests — `feedWithEvidenceBecomesActiveRouteForOnboardedJournal`, `unonboardedJournalGetsVerifiedRoute`,
  `noEvidenceIsUnconfirmedWithoutRoute`, `wordpressNewsFeedIsNotAdded`, `existingRouteOfAnyStatusIsNeverReAdded`
  (review focus 5: a PAUSED and a BROKEN route of the URL), `autoTaskWithSwitchOffFetchesNothing`,
  `manualTaskRunsWithSwitchOff`, `uncheckedTemplateNotUsed`, `homepageRefusedIsRefused`, `excludedHostNeverFetched`;
  `sweepEnqueuesBatchesAndContinues`; scheduler `monthlyOnlyDueJournalsAndOnlyWhenSwitchedOn`; web
  `promotionEnqueuesAutoDiscovery`, `discoverNowEnqueues`, `detailShowsFeedDiscovery`; frontend
  `showsDiscoveryOutcomeAndAddsCandidate`.
- [ ] Step 2: run the named tests → FAIL.
- [ ] Step 3: implement.
- [ ] Step 4: same → PASS; `$TMPDIR/m.sh -pl indexer -am verify -Dit.test='SiteLookupIT,VerifyRouteHandlerIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] Step 5: commit `feat: feed discovery for followed journals, off until switched on`.

### Task 8: Registration hints

**Files:**
- Modify: `indexer/.../registry/RouteHint.java` (Javadoc), `Candidate.java` (`List<RouteHint> routes`),
  `CandidateRegistry.java` (stores each hint as today's single one), `RegistrationResolver.java` (`Resolution` carries
  `List<RouteHint> routes`), `RegistrationIdentifier.java`, `discovery/PkpBeaconDiscovery.java` (one-element list),
  `PageFacts.java` (adds the FEED hint: OJS gateway RSS 1.0, else the first feed link; never a WordPress `/feed/`)
- Test: `RegistrationResolverTest`, `CandidateRegistryIT`, `PageFactsTest`

**Interfaces:** `record Candidate(…, List<RouteHint> routes, boolean evidence)` (the old constructor keeps working with
a single hint or null); FEED hint config `{"url": "<feed>"}`; stored PENDING, origin REGISTERED, verified on promotion
as today; no feed is fetched at registration.

- [ ] Step 1: failing tests — `ojsRegistrationGivesOaiAndFeedHints`, `wordpressFeedNotHinted`,
  `bothHintsStoredPending` (IT), `beaconStillOneOaiHint`.
- [ ] Step 2: run → FAIL. Step 3: implement. Step 4: run + `CandidateRegistryIT`, `IdentifySourceHandlerIT` → PASS.
- [ ] Step 5: commit `feat(indexer): registrations by URL suggest the journal's feed`.

### Task 9: The feed lead measure

**Files:**
- Modify: `indexer/.../layer/coverage/CoverageCheckHandler.java` (after `contribution(day)`: `feedLead.upsert(compute(day))`),
  `web/.../api/AdminStatusController.java` (`feedLead` = the newest row),
  `frontend/src/pages/admin/AdminStatusPage.tsx` (a line under the layer section: "Feeds: first for n works in 28 days,
  median n h ahead (p90 n h); n only in feeds"), `frontend/src/api.ts`
- Test: `CoverageCheckHandlerIT` (a `feedLeadRowWritten` case), the status endpoint IT, `AdminStatusPage.test.tsx`

- [ ] Steps: failing `feedLeadRowWritten`, `statusCarriesFeedLead`, `statusPageShowsFeedLead` → implement → PASS →
  commit `feat: how far feeds are ahead of Crossref and OpenAlex, on the Status page`.

### Task 10: Docs

**Files:**
- Modify: `docs/adr/0013-feeds-and-crawling-policy.md` (an amendment: the lookup, discovery with evidence, switch off
  by default, excluded hosts), `CLAUDE.md` (endpoints, task types `LOOKUP_SITE`, `DISCOVER_FEEDS`,
  `DISCOVER_FEEDS_ALL`, properties `garrulus.lookup.*`, `garrulus.discovery.feeds.*`, `DISCOVER_FEEDS=2` in the type
  limits, the search by site), `docs/archive/dev-checks/m6d-dev-check.md` (a "Phase 4" section: local run of a lookup against WireMock or
  a public test site; garrulus.app checklist with Markus's go-ahead: add `DISCOVER_FEEDS=2` to
  `GARRULUS_INDEXER_TYPE_LIMITS` in the server's env, because it sets the variable explicitly; live-check each
  template row and fill `checked`; lookups of the research journals; `DISCOVER_FEEDS` on five journals by hand; then
  switching discovery on and `DISCOVER_FEEDS_ALL`; the query for the most frequent homepage hosts; zobodat.at stays
  excluded until agreed), the spec's status line ("built").
- [ ] Steps: write; `$TMPDIR/m.sh verify` and `cd frontend && npm test && npm run build` → PASS; commit
  `docs: M6d phase 4 in ADR-0013, CLAUDE.md and the dev check`.

## Verification (end to end)

1. `mvn -B verify` and `cd frontend && npm test && npm run build` green.
2. Local run (db, indexer on 18081, web on 18080, harvest switch off): look up a WireMock-served OJS site from the
   Journals page; the report shows the journal, the gateway feed recommended and the OAI endpoint; "Add as feed route"
   creates a PENDING route that `VERIFY_ROUTE` passes.
3. `POST /api/admin/sources/{id}/discover-feeds` on a CORE journal with a homepage: a route `DISCOVERED`, or an outcome
   shown on the journal page.
4. After deploy (Markus): the phase-4 checklist of the dev check.
