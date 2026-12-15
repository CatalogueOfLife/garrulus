# M6d phase 4: feed discovery and the admin site lookup

Status: built, 2026-12-09 (ADR-0013 amendment, CLAUDE.md, `docs/archive/dev-checks/m6d-dev-check.md` "Phase 4"; the production steps wait for Markus's go-ahead). Builder check done; calls marked below. Extends `2026-12-09-m6d-feeds-and-reach-design.md` (the M6d design, "Feed discovery",
goals 1 and 2, phase 4) and ADR-0013. Where this document and the M6d design differ, this one wins for phase 4.

## Intent

Phases 1 and 2 built the `FEED` layer, but a feed route still has to be found and pasted by hand. Markus wants two
things from phase 4:

- **An admin tool:** paste any address (a journal homepage, an article page or a feed) and see at once whether
  Garrulus already knows the journal, which feeds and other routes the site offers, each already checked, and add the
  right one with one click (the answer takes up to a minute or so: the crawl delays hold for an admin too). ("Adding a website to find the feed to register would be nice, checking if it did exist
  already.")
- **Discovery for every followed journal** (M6d goal 2, Markus chose reach B): Garrulus finds the feeds of the journals
  it follows by itself, so the earliest alerts reach every followed journal that has a feed.

The lookup comes first: it is useful on its own, it is the same machinery discovery needs (read a site, collect
candidate feeds, check them against a journal), and it lets the machinery be tried on real sites, one at a time, before
a sweep fetches 2,216 homepages.

## Goals

1. **Admin search by site:** the Journals page search also finds a journal by its homepage host and by the URL in any
   of its routes (feed `url`, OAI `base`, Magtech `site`).
2. **Site lookup** (admin): any public http(s) address in, a report out: the known journals it matches and why, the
   feeds found with their check results, other routes the site offers (OAI on OJS, Magtech), and actions that use the
   existing admin endpoints.
3. **`DISCOVER_FEEDS`** for followed journals: publisher templates, homepage autodiscovery, check and choose; the winner
   becomes a `FEED` route (origin `DISCOVERED`). Uses the lookup's engine.
4. **Registration hints:** a user's registration by URL also yields a `FEED` route hint from the page's feed links.
5. **The sweep:** one admin task enqueues `DISCOVER_FEEDS` for every followed journal; afterwards monthly for followed
   journals that still have no feed route.
6. **The measure of goal 1** (M6d design, coverage section): the share of LIVE works `FEED` finds first and the hours
   it gains over Crossref/OpenAlex, on the Status page.

## Non-goals

- Publisher-wide (`multi`) feeds: phase 6. A lookup that finds a feed whose items belong to several journals reports it
  ("items of several journals") and offers no action.
- The PDF route (phase 3), Zenodo/DataCite/J-STAGE layers (phase 5), WebSub.
- Lookups for ordinary users. The user-facing registration stays as it is, plus the feed hint (goal 4).

## Anti-goals

- A lookup must have **no side effects** on the registry: it creates no candidate, signal, route or work. Only the
  admin's click on an action does, through the endpoints that exist today.
- Nothing is fetched outside the crawling policy (robots.txt, delays, opt-outs; ADR-0013), and `web` still makes no
  outbound request except the existing route-config DNS check.
- The deploy must not start fetching every followed journal's homepage on its own: the sweep and the monthly run are
  off until Markus switches them on.
- No fetch from zobodat.at before the call on 2026-12-18 (and after it only as agreed there).

## Approaches

- **A (chosen): an indexer task with a result table, the page waits for the answer.** `web` stores the request and
  enqueues `LOOKUP_SITE`; the indexer reads the site and writes the report; the admin page polls until it is there
  (up to a minute or so). This is how registrations already work (`IDENTIFY_SOURCE`), and it keeps the two-app rule.
- B: `web` fetches the site itself. Rejected: it breaks the rule that `web` makes no outbound request, and would need
  the crawling policy, robots cache and DNS pinning in `web` too.
- C: reuse the user registration by URL. Rejected: a registration creates a candidate and a signal (side effects),
  needs an account flow, and stops at "no ISSN found" for exactly the sites the lookup is for.

## Design

### 1. Admin search by site

`GET /api/admin/sources?q=` (the Journals page) also matches when `q` parses as an http(s) URL or a bare host:

- the journal's homepage host equals the host of `q` (`HomepageHost.of`, lower case, `www.` ignored) and, when `q`
  has a path, the homepage is a prefix of `q` or `q` of the homepage (on a platform host such as
  `onlinelibrary.wiley.com` the host alone would list hundreds of journals), or
- one of its routes' config URLs (`url`, `base`, `site`, normalised with `WebUrls.normalise`) equals `q` normalised,
  or starts with it when `q` is a site root.

Title, ISSN and OpenAlex matching stay as they are. No new index is needed at today's size (about 60,000 sources and
a few thousand routes); the query stays one statement.

### 2. Site lookup

**Endpoints** (admin session or token, as all `/api/admin/**`):

- `POST /api/admin/lookups` `{"url": "...", "force": false}` → 202 `{"id": n}`. The URL must pass
  `RouteConfigCheck.urlProblem` (public http(s) host; the existing DNS check), else 400 with the reason. The same
  normalised URL looked up within the last hour returns that lookup's id unless `force` is true. Enqueues
  `LOOKUP_SITE {"lookupId": n}` at `LIVE`, key `lookup-site:<n>`.
- `GET /api/admin/lookups/{id}` → `{"id","url","state","reason","created","finished","result"}`; state `QUEUED`,
  `RUNNING`, `DONE` or `FAILED`.
- `GET /api/admin/lookups?limit=20` → the newest lookups (url, state, created, the best match's title), for a "recent
  lookups" list.

**Table `site_lookup`** (V16): `id`, `url` (as typed), `url_norm`, `requested_by` (account id, null for the token),
`created`, `started`, `finished`, `state`, `reason`, `result jsonb`. Rows older than 7 days are deleted by a daily purge
in the indexer.

**`LOOKUP_SITE`** (indexer): one task, no continuation, at most 90 seconds in total (a deadline over all steps,
`garrulus.lookup.deadline`). The crawl delays are not shortened for a lookup (a site's `Crawl-delay` holds for an admin
too), so fetches go in a fixed order: the page, its own feed links, the OJS gateway, the templates, the WordPress
`/feed/` guess; whatever the deadline leaves is reported as "not checked: time limit". A plain small site takes about
30 to 45 seconds (5 seconds between requests to one host). Steps:

1. **Read the address.** Fetched like a registration's URL (`JournalPage`: public hosts, DNS pinned, redirects checked,
   2 MB, `text/html` or a feed type), within the crawling policy. If the address is itself a feed (it parses with
   `FeedParser`), it is the first candidate and the feed's channel link is read as the page. A crawl refusal or an
   unreachable page is the lookup's `FAILED` reason ("robots.txt disallows this page", "the site asks not to be
   searched (search=no)", "site unavailable, try again later"); a lookup never defers, the admin is waiting.
2. **Collect from the page:** ISSNs and title (the registration rules: `citation_*`, PRISM, Dublin Core metas, text,
   Magtech path), feed links (`<link rel="alternate" type="application/rss+xml|atom+xml|rdf+xml">`, resolved against
   the page), the site kind: OJS (generator meta: its journal base, the OAI endpoint `…/oai` and the feed gateway
   `…/gateway/plugin/WebFeedGatewayPlugin/rss`), Magtech (footer or path), Blogger, WordPress (generator meta).
3. **Template candidates:** the rows of `feed-templates.tsv` (section 3) whose host matches the page's host (or a
   matched journal's homepage host), filled with the page's or the matched journal's ISSNs and path parts.
4. **Match known journals**, each with its reasons:
   - an ISSN of the page (directly or through `issn_link`'s ISSN-L);
   - the homepage host, counted only when at most 3 journals share that host; on a shared platform host (Wiley,
     MDPI, Taylor & Francis, OJS hosting services) the reason is the homepage path instead: the journal's homepage is
     a prefix of the address, or the address of the homepage;
   - a route whose URL equals the address, a candidate feed or the OJS OAI endpoint;
   - the title key of the page title (`JournalTitleKey`);
   - DOIs of the candidate feeds' items that are works in Garrulus (count per journal).
   At most 5 journals, ordered by the number of reasons, then DOI count. CEASED and EXCLUDED journals are shown with
   their status.
5. **Check the candidate feeds** (at most 6, page links first, then templates, then the WordPress `/feed/`): `FeedFetch`
   and `FeedParser`, then per feed: format, item count, share of items with a DOI and with an abstract, newest item
   date, and for each matched journal whether the items belong to it (the `VERIFY_ROUTE` rule, moved into a shared
   `FeedCheck` used by both). For a journal with fewer than 5 works the item match cannot decide, and `FeedCheck`
   looks for **positive evidence** instead: an item's ISSN (`prism:issn`, `prism:eIssn`) or journal name
   (`prism:publicationName`, `dc:source`) matching the journal, or the feed's channel title having the journal's title
   key. Its answer is then "belongs", "does not belong" or "no evidence" (shown as such). A feed whose items match no journal but several different ISSNs is marked "items of
   several journals (publisher feed)".
6. **Recommend:** among feeds that pass for the best-matched journal, prefer DOIs, then abstracts, then most items (the
   discovery rule). Without a matched journal, the same order among feeds that parse.

**The report** (`result`): `page` (final URL, title, ISSNs, site kind), `matches` (journal id, title, tier,
publication status, reasons, whether it already has a route of that feed or an ACTIVE feed route), `feeds` (URL,
origin page/template/guess, format, items, DOI and abstract shares, newest date, per-journal belongs, problem,
recommended), `otherRoutes` (OAI and Magtech hints with their config), `notChecked`.

**The page** (Journals page, a "Look up a website" box next to "Add a journal"; a result view at
`/admin/lookups/<id>`, so a result can be linked):

```
Look up a website   [ https://…                           ] [Look up]

https://www.example-journal.org/   OJS · "Bulletin of Examples" · ISSN 1234-5679

Known journals
  Bulletin of Examples (CORE, onboarded)   ISSN 1234-5679 · homepage host · 18 of 20 feed DOIs
    no feed route yet

Feeds found
  ★ …/gateway/plugin/WebFeedGatewayPlugin/rss   RSS 1.0 · 20 items · DOIs 100% · abstracts 95% · belongs ✓
    …/gateway/plugin/WebFeedGatewayPlugin/atom  Atom · 20 items · DOIs 0% · abstracts 95% · belongs ✓
    …/feed/                                     RSS 2.0 · 10 items · belongs ✗ (news)
  Also: OAI-PMH …/index.php/bex/oai (OJS)

  [Add ★ as feed route to Bulletin of Examples]   [Add OAI route]
  (no match:)  [New journal from this site…]
```

**Actions** (all through existing endpoints; the lookup's own row is never the source of truth):

- "Add as feed route" (also offered for a feed with "no evidence", the admin decides) → `POST /api/admin/sources/{id}/routes` with `{"layer":"FEED","config":{"url":…}}`; the route
  is PENDING and `VERIFY_ROUTE` runs as today (a second fetch, cheap, and it keeps one place that decides ACTIVE or
  VERIFIED). Disabled when the journal already has that route.
- "Add OAI route" / "Add Magtech route" → the same endpoint with the hint's config.
- "New journal from this site" → opens "Add a journal" prefilled: the ISSN form when the page has an ISSN no journal
  holds, else the "No ISSN" form (title, homepage, the recommended feed as route); the admin chooses the tier. The
  existing 409s (ISSN held, same title and host) still apply.

### 3. Publisher templates

`indexer/src/main/resources/feed-templates.tsv`, columns `host` (exact, or `*.domain`), `template`, `needs`, `note`.
Columns also `checked` (the date the row was fetched live and passed, empty until then). Placeholders: `{issn}` and
`{issn_nohyphen}` (Garrulus does not store which ISSN is the electronic one, so a row is filled with each of the
journal's ISSNs in turn, at most 2), `{homepage}`, `{path1}`, `{path2}` (path segments of the homepage),
`{lastpath}` (its last segment), `{sub}` (the first host label), `{ojs}` (the OJS journal base). A row is used only
when every placeholder it names can be filled. Start set: Wiley (`onlinelibrary.wiley.com/feed/{issn_nohyphen}/most-recent`),
Taylor & Francis (`tandfonline.com/feed/rss/{lastpath}` from `/toc/<code>/current` or `/journals/<code>`), MDPI
(`mdpi.com/rss/journal/{path2}` from `/journal/<slug>`), Pensoft (`{sub}.pensoft.net/rss.php`), OJS gateway (any host
whose page is OJS: `{ojs}/gateway/plugin/WebFeedGatewayPlugin/rss`), Eco-Vector, Sinaweb (`ju.rss` at the site root),
Blogger (`/feeds/posts/default`); concrete forms from the research documents where they give one. Magtech and
J-STAGE hosts get no feed template (their own layers). The builder does not fetch live publisher sites: rows ship with
`checked` empty. **An unchecked row is used by the lookup** (the admin sees what it gives) **but not by discovery**;
the dev check lists the rows to check live with Markus's go-ahead, and a passing row gets its date. Later rows come from
the most frequent homepage hosts of the followed journals (a query in the dev check).

### 4. `DISCOVER_FEEDS`

As in the M6d design ("Feed discovery"), with these decisions:

- `DISCOVER_FEEDS {"sourceId": n}` at `BACKFILL`, key `discover-feeds:<n>`, for an active CORE/BROAD journal that is
  not CEASED and has no PENDING, VERIFIED or ACTIVE `FEED` route; otherwise DONE without a fetch. It needs a homepage or
  a template that matches by ISSN (Wiley by `eissn` works without a homepage).
- It runs the lookup's engine on the journal's homepage (steps 2, 3, 5, 6, with the journal as the only match; no
  site-wide matching). Outages defer the task (no attempt), as the other layer tasks do; crawl refusals end it DONE
  with the outcome recorded.
- **Outcome**, kept per journal in `source_feed_discovery` (V16: `source_id` primary key, `run_at`, `outcome`
  (`ROUTE_ADDED`, `NO_FEED`, `NONE_BELONGS`, `UNCONFIRMED`, `REFUSED`, `NO_HOMEPAGE`), `candidates jsonb` as the lookup's `feeds`),
  shown on the journal's admin page ("Feed discovery: 2026-12-20, no feed found" with the candidates).
- **Unattended only with evidence:** discovery adds a route only for a feed that belongs to the journal by the item
  match (5 or more works) or by positive evidence (fewer works; see the lookup, step 5). A feed with "no evidence"
  is not added: the outcome is `UNCONFIRMED` with the candidates, shown on the journal's admin page for the admin to
  add by hand. So a society's news feed on a WordPress homepage never becomes a route by itself.
- **Winner:** a `FEED` route, origin `DISCOVERED`, `verified_at` set; ACTIVE when the journal is onboarded, else
  VERIFIED (the built rule). A route an admin removed or paused is never re-added by discovery (a route of that URL
  exists in any status → no new route).
- **Triggers** (only when `garrulus.discovery.feeds.enabled`, default **false**, env
  `GARRULUS_DISCOVERY_FEEDS_ENABLED`): a promotion to CORE/BROAD, the end of `IDENTIFY_SOURCE` for a followed journal,
  the sweep, and the monthly cron `garrulus.discovery.feeds.cron` (`0 0 2 2 * *` UTC, behind the harvest switch) for
  followed journals without a feed route whose last outcome is older than 90 days (`NO_FEED`, `NONE_BELONGS`,
  `UNCONFIRMED`, `NO_HOMEPAGE`) or 180 days (`REFUSED`). A journal without any outcome is not due for the cron: only
  the sweep, a promotion or an identification reaches it, so switching discovery on never starts the full sweep by
  itself. The switch gates only these automatic triggers: a `DISCOVER_FEEDS` or `DISCOVER_FEEDS_ALL` an admin enqueues
  runs regardless (to try it on one journal first).
- **Sweep:** admin task `DISCOVER_FEEDS_ALL {"afterId":0,"batch":200}`: enqueues `DISCOVER_FEEDS` for followed
  journals in id order, continues per batch at `BACKFILL`. Never enqueued by a deploy or a migration.
- **Excluded hosts:** `garrulus.discovery.feeds.exclude-hosts` (comma-separated, default `zobodat.at`): no lookup step,
  discovery or template fetches anything from them; a lookup of such an address answers `FAILED` "excluded host".
- Load: one homepage read plus at most 6 feed reads per journal, within the crawl delays; `DISCOVER_FEEDS` joins the
  type limits (`DISCOVER_FEEDS=2`), so 2,216 journals take some days in the background.

### 5. Registration hints

`RegistrationResolver` (registration by URL) adds the best `rel=alternate` feed link of the page (the OJS gateway RSS
1.0 first, else the first RSS/Atom link; no WordPress `/feed/`) as a `FEED` route hint `{"url":…}`. As with today's
OAI and Magtech hints it stays PENDING and is verified only when the journal is promoted. No feed is fetched at
registration. A page can now give two hints (an OJS page: OAI and FEED), so `Resolution`/`Candidate` carry a list of
hints instead of one. A page without an ISSN still ends `NO_ISSN_FOUND` as today: ISSN-less candidates from user
registrations are not part of phase 4 (an admin reaches such sites through the lookup).

### 6. The measure

The coverage check (daily, `COVERAGE_CHECK`) writes one `feed_lead` row (V16: `day`, `works`, `median_hours`,
`p90_hours`, `only_feed`) over the LIVE works created in the 28 days up to its day, like `layer_contribution`: for works
that `FEED` saw before Crossref or OpenAlex did, the median and 90th percentile of the hours between the first `FEED`
sighting and the first Crossref/OpenAlex sighting; `only_feed` counts works `FEED` found that neither has seen 14 days
after their first sighting (journals without DOIs), so works simply not yet seen elsewhere are not counted. The Status
page shows the newest row ("Feeds: first for n works in 28 days, median n h ahead; n only in feeds").

## Constraints

- Free services only; no keys. Crawling policy and `PublicHost` rules for every fetch; `JournalPage`'s pinned fetch for
  the address an admin types.
- `web` makes no outbound request except `RouteConfigCheck`'s DNS check. Schema changes in one migration `V16`.
- The lookup is admin-only (`/api/admin/**`); its report shows only public data from the site and Garrulus's own
  journal data.
- Tests use WireMock and synthetic pages and feeds (the fixture rule of phases 1–2: real text only from CC BY sources).

## Left to the builder

- The exact shape of the shared engine (one class used by `LOOKUP_SITE` and `DISCOVER_FEEDS`), and how `FeedCheck`
  is cut out of `VerifyRouteHandler`.
- The polling interval of the result page (about 1 s, giving up with a message after 3 minutes).
- The query form of the site search, as long as it stays one statement and uses the existing indexes where it can.
- Whether "recent lookups" is a list on the Journals page or its own small page.

## Phasing within phase 4

1. Admin search by site (small, ships on its own).
2. Site lookup: V16 (`site_lookup`), endpoints, `LOOKUP_SITE`, the page, `FeedCheck`, templates file with the start set.
3. `DISCOVER_FEEDS`, `source_feed_discovery`, triggers, sweep, excluded hosts (switch off).
4. Registration hints.
5. The measure (`feed_lead`, Status page).
6. Docs: ADR-0013 amendment, CLAUDE.md, a phase-4 section in `docs/archive/dev-checks/m6d-dev-check.md` (the template live checks, the
   first lookups on the research journals, switching discovery on and the sweep, each with Markus's go-ahead).

## Calls made after the builder check (author's, for Markus to check)

1. Discovery adds a route by itself only with evidence; for a journal with fewer than 5 works that means an item ISSN or
   journal name, or the channel title, matching the journal. Otherwise `UNCONFIRMED`, left to an admin.
2. No electronic/print ISSN distinction exists, so templates try each of a journal's ISSNs (at most 2).
3. Template rows ship unchecked: the lookup uses them, discovery only after a live check in the dev check.
4. Registration hints become a list (OJS pages give OAI and FEED); pages without ISSN stay `NO_ISSN_FOUND`.
5. A journal without a discovery outcome is not due for the monthly cron; the switch gates automatic triggers only.
6. A lookup keeps the crawl delays: up to 90 seconds, fixed fetch order, the rest "not checked".
7. On shared platform hosts the homepage path, not the host, is the match reason (in the lookup and the search).
8. `feed_lead` is a 28-day window; "only in feeds" counts works unseen elsewhere 14 days after their first sighting.
