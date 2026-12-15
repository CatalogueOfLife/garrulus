# M6d: feeds and reach beyond OpenAlex — design

Date: 2026-12-09. Status: approved by Markus on 2026-12-09. Phases 1 to 6 are built (phase 3, the PDF content route, on 2026-12-10: V20, ADR-0013 amendment; phase 6 on 2026-12-10: publisher feeds, `multi` scope, V17, ADR-0013 amendment; phase 5 on 2026-12-09: the Zenodo, DataCite and J-STAGE layers and the OAI
`sourceFilter`, ADR-0013 amendment); where the build differs from the text below, ADR-0013 and the corrections marked "built:" are right.

Research input: `docs/research/2026-12-09-journals-without-openalex.md` (with its TSV, the endpoints and configs of
every structured route found), `docs/research/2026-12-09-html-adapter-sites.md` and
`docs/research/2026-12-09-feeds-and-scrapers-prior-art.md`. They cover the 2025 new-species journal list
(`mdoering/new-species-2025`, `data/lists/journals_2025.tsv`), checked against garrulus.app; research of the 173
journals of that list Garrulus cannot harvest (2,261 species of 2025), a sample of ten journal feeds, and prior art on
feeds and scrapers. The follow-up M6e (per-site HTML adapters) gets its own design; it builds on the robots.txt policy,
the `URL` identifier and the item model defined here.

## Intent

Garrulus is an alerting site: users follow taxa, names and journals and want to hear about a new paper as early as
possible, with as much text as possible to find names in (Markus, 2026-12-09: "The earlier and richer the better for
an alerting site"). Two gaps remain after M6:

1. **Timeliness and richness for the journals Garrulus already follows.** Crossref and OpenAlex arrive a day or more
   after publication, and for many publishers (Wiley, Elsevier, Taylor & Francis) without an abstract. Journal feeds
   carry the new article on the day it appears, usually with its abstract (checked 2026-12-09: Pensoft 99 of 100 items,
   MDPI 97/100, Zootaxa 9/10 with the italics of names kept, Wiley 12/13; Taylor & Francis none).
2. **Journals no service covers.** 173 journals of the 2025 list (2,261 new species) have no OpenAlex record and no
   Crossref DOIs since 2024, and 65 of them have no ISSN, which today keeps them out of Garrulus altogether. Some of them
   are on Zenodo (outside the BLR community), J-STAGE (JaLC DOIs, not in Crossref), DataCite, or publish a feed.

Garrulus sees itself as the successor of uBioRSS (Markus, 2026-12-09: "we should support RSS/Atom - we are the
successor of uBioRSS"), so feeds become a full harvest layer, not a niche route. **This reverses the M6 non-goal**
"generic publisher RSS/Atom feeds as a harvest layer"; ADR-0013 records the reversal and the crawling policy below.

## Goals

1. **Feed layer (`FEED`).** RSS 0.9x/2.0, RSS 1.0 (RDF, with the PRISM and Dublin Core modules) and Atom feeds are
   routes like OAI and Magtech routes. Every item becomes a work at once (store and merge, approach A below); a later
   Crossref/OpenAlex record of the same DOI merges into it and its fields win by rank. Feeds are polled every 3 hours
   with conditional requests.
2. **Feed discovery for every followed journal.** Garrulus finds the feeds of the journals it follows by itself:
   publisher templates (feed URL built from an ISSN or the homepage), then the journal homepage's
   `<link rel="alternate">`. Found feeds are checked against the journal's known works before they are harvested.
3. **Publisher-wide feeds.** A feed whose items belong to several journals places each item by its ISSN or journal
   name; an item of a journal Garrulus does not know is a discovery signal.
4. **Richer items.** An item without a DOI gets one request to its own article page for the `citation_*` (Highwire),
   Dublin Core and PRISM meta tags (as the Magtech layer already does), within the crawling policy.
5. **Journals without ISSN or OpenAlex id.** An admin can add a journal by title and homepage (plus a route), and a
   user's registration by URL can produce one when the page offers a route. ISSNs can be added to a journal later.
6. **Three repository layers:** `ZENODO` (a community, or a query such as the journal title, outside BLR's
   `biosyslit`), `DATACITE` (a DOI prefix or client, optionally a query) and `JSTAGE` (a J-STAGE journal code).
7. **A crawling policy in `PoliteHttp`.** robots.txt (RFC 9309) is read and obeyed for every fetch from a journal's
   or publisher's own site, with its `Crawl-delay`; machine-readable opt-outs are recorded and obeyed (see "Crawling
   policy"). Today Garrulus reads no robots.txt at all; M6e cannot start without this.
8. **PDFs as a content route** (Markus, 2026-12-09: "yes add it. And always store the pdfs, not just the extracted
   text, as these are the true source of everything, e.g. in case the GROBID extraction step gets improved"). A work
   without structured full text whose record names a free PDF gets it downloaded, stored and converted by GROBID.
9. **The data found by the research goes in:** routes for the journals the research placed on OAI, Zenodo, DataCite,
   J-STAGE and feeds (a seed file), and the corrected ISSNs (14 journals).

## Non-goals

- Per-site HTML adapters (M6e, its own design after this one).
- PDFs of works that have none of the new layers' PDF links (e.g. OpenAlex `best_oa_url` for the whole backlog): a
  later decision, by storage (see "PDF content route").
- Preprint servers and their subject feeds (bioRxiv): not journals.
- Folding the Magtech layer into `FEED`: Magtech keeps its own layer (its feeds need the per-item page for DOI and
  language, which it already does well).
- Headless browsers or JavaScript rendering of any kind.
- Any fetch from ZOBODAT before the agreement of the video call on 2026-12-18.
- Outgoing feeds: Garrulus already serves Atom feeds per taxon, name, journal and follow; unchanged.

## Anti-goals

- Getting around a refusal. A 403/406, a bot challenge, a robots.txt disallow or an opt-out ends the fetch; Garrulus
  never sends a browser User-Agent and never retries such a refusal from elsewhere.
- Flooding small sites: a society's site must never see more than one Garrulus request every few seconds.
- Storing thin feed items as if they were complete: an item without an abstract is a title-only work and is labelled as
  such (text level `TITLE_ONLY`), and it gets richer by merge, never by guessing.
- A second identity system: feed items, Zenodo, DataCite and J-STAGE records merge through the existing identifiers.

## Approaches considered

**Feeds** (Markus chose A on 2026-12-09):

- **A. Store and merge (chosen).** Each item becomes a work of layer `FEED` at once; Crossref/OpenAlex/OAI records of
  the same DOI or landing URL merge into it later and win field by field through the layer ranks. Earliest alert,
  works without DOIs too; enrichment comes from the item's own page (no DOI) or from the later merge (DOI).
- **B. Feeds as a trigger.** A DOI in a feed starts an immediate Crossref/OpenAlex lookup and the feed's own data is
  dropped. Simpler, but loses everything without a DOI (most small journals) and articles whose DOI is not registered
  yet (early view), and drops the feed's abstract, which Crossref often lacks.
- **C. Feeds as a discovery signal only** (the M6 plan). Too late and too thin for alerting.

**Reach of feeds** (Markus chose B on 2026-12-09): **A.** feeds only as routes for journals no other layer reaches, added by hand; **B (chosen).** a full layer with discovery for every followed journal, polled every few hours, with publisher-wide feeds placed per item.

**Site adapters** are M6e. Their declared direction (Markus, 2026-12-09: "an extensible framework with checks if
the adapters are broken and potentially need a scraping code update"): adapter specs in the repository, reviewed and
tested against stored pages in `mvn verify`, with live canary checks; not selectors edited in the database.

## Design

### Crawling policy (`PoliteHttp`)

Applies to every request to a host that is not a configured service (`HarvestConfig.SERVICE_URLS`) or a
`trusted-hosts` entry: feeds, journal homepages, article pages, Magtech sites, `JournalPage` (registration), and later
M6e. OAI-PMH requests are exempt from robots.txt: an OAI-PMH endpoint is an explicit invitation to harvest, and a
robots.txt written for web crawlers may disallow the path of an OAI endpoint (existing OAI routes must not break).
They keep their own 2 s spacing.

- **robots.txt** (RFC 9309, parsed with crawler-commons' `SimpleRobotRulesParser`, agent token `garrulus`), cached per
  scheme+host+port for 24 hours in memory and in a table (built: `crawl_host`, V14: robots status and body, fetched,
  content signal, TDM reservation, search refused) so a restart does not refetch every file. 2xx: the rules; 4xx (404
  included): allow all; 5xx, 429 or an unreachable robots.txt: disallow all for now (retry after 1 hour), as RFC 9309
  says. A disallowed URL throws a non-retryable `CrawlRefused(reason)`; a route meeting it goes `BROKEN` with
  "robots.txt disallows …". Built: an unavailable robots.txt (`ROBOTS_UNAVAILABLE`) is an outage, not a refusal: the
  task is deferred 30 minutes without an attempt and the route stays as it is, never `BROKEN` (ADR-0013). Exempt from
  the whole policy: configured services, `trusted-hosts` and the Pensoft content channel (OAI-PMH as said above).
- **Crawl-delay** is honoured per host (capped at 60 s; a larger value is treated as 60 s and logged once). Without
  one, journal sites get at least 5 s between requests (`garrulus.crawl.min-delay`, 5s); large publisher hosts are
  listed with a smaller spacing (`garrulus.crawl.host-delays`, e.g. `onlinelibrary.wiley.com=1s`).
- **Opt-outs.** Read from robots.txt (`Content-Signal` lines, where Cloudflare puts them), response headers and HTML
  meta of fetched pages: `tdm-reservation: 1` (W3C TDMRep, header
  or meta, or `/.well-known/tdmrep.json` when a page points to it), IETF aipref / Cloudflare `Content-Signal` with
  `search=no`. Garrulus's use is search and indexing of names; `ai-train=no` does not concern it and is only recorded.
  An opt-out found is stored on the route (`source_route.opt_out` text) and reported on the admin journal page.
  What an opt-out does (Markus, 2026-12-09, approving the proposal): `search=no` stops the route (`BROKEN`, reason
  given); `tdm-reservation` is recorded and shown but does not stop harvesting metadata and abstracts. Built: a
  `tdm-reservation` (header or page meta) is recorded in `crawl_host` (`tdm_reserved_at`) only, not on the route and not
  shown on the admin pages, and `/.well-known/tdmrep.json` is not read; both belong to phase 3 (PDFs), the only thing
  it stops.
- **Identification:** the existing `Garrulus/<version> (+https://www.catalogueoflife.org)` User-Agent, always.
- **Conditional requests:** `PoliteHttp` gets a `getConditional(uri, etag, lastModified)` that sends `If-None-Match` /
  `If-Modified-Since` and reports a 304 as "unchanged". Feeds use it; M6e will.

### Identifiers

- **`URL`** (new work scheme): an article's landing page URL, normalised: lower-case scheme and host, default port
  dropped, fragment dropped, tracking parameters dropped (`utm_*`, `af=R`, `rss=1`, `source=rss`, `ref=rss`), trailing
  slash removed. Feed items, J-STAGE articles, M6e records, and OAI records whose `dc:identifier` is an http(s) URL (the
  landing page of OJS and DSpace journals, which feeds of the same journals link to) carry it. Crossref and OpenAlex do
  not emit it (their works have DOIs, and feeds of DOI journals carry the DOI). **A `URL` match is weak:** it joins two
  works only when both belong to the same journal (`source_id`), so a link shared by many articles (an issue page, a
  homepage) never merges different journals' works; a feed item whose link is an issue or listing page (the same URL
  on several items of one feed) does not carry it. Built: such a link (or guid URL, or DOI) is dropped from every item
  that shares it, and an item left without any identifier is not stored at all: with no identifier it could not be
  found again and would be stored anew on every poll (a per-item key is later work; the route's `last_error` counts
  them). Label "Web page", link the value itself. Normalisation rules are tested on the sample feeds.
- `ZENODO` (new work scheme): a Zenodo record id outside BLR. BLR keeps its scheme for records of its community
  (a Zenodo record found by both is the same id under two schemes; the merge joins them through the DOI).
- `JSTAGE` (new work scheme): `<cdjournal>/<vol>/<no>/<article code>`, link
  `https://www.jstage.jst.go.jp/article/{v}/_article`.
- DataCite records carry their DOI; no new scheme.

### Feed layer (`FEED`)

- **Route config** `{"url": "<feed URL>", "scope": "journal"|"multi"}` (`scope` default `journal`). Layer rank: Crossref,
  OpenAlex, Europe PMC, OAI and Magtech win every bibliographic and access field they have; a feed's value wins only
  over none (exact ranks left to the builder).
- **Parser.** Our own StAX parser (ROME's last release is from 2023): RSS 0.9x/2.0, RSS 1.0 (RDF), Atom 1.0, with the
  `dc:`, `prism:`, `content:encoded` and `media:` modules. Per item: title, link (Atom `rel=alternate`), guid/id,
  authors (`dc:creator`, `author`, `atom:author/name`), date (`prism:publicationDate`, `dc:date`, `pubDate`,
  `published`, `updated`; built: `prism:coverDate` last, and a date more than 7 days ahead, such as the issue date
  Wiley and Taylor & Francis give, is dropped), DOI (`prism:doi`, `dc:identifier` `doi:`/`https://doi.org/`, a DOI
  written with a label in the item text ("doi: 10…", "DOI 10…"), else the first DOI in the link or the text; built: a
  DOI carried by two or more items of the feed is dropped from them), ISSN (`prism:issn`, `prism:eIssn`), journal name (`prism:publicationName`, `dc:source`), volume,
  issue, pages (`prism:volume`, `prism:number`, `prism:startingPage`/`endingPage`), licence (`dc:rights`, `cc:license`,
  `prism:copyright`, mapped by `LicencePolicy`), abstract (the longest of `description`, `content:encoded`, `summary`,
  `content`, as HTML).
- **Abstract cleaning.** Item HTML often wraps the abstract in citation lines ("ZooKeys 1299: 193-206", "DOI: …",
  "Authors: …", link lists "HTML / XML / PDF"): a cleaner strips such paragraphs and an "Abstract:" prefix, keeps
  `<i>/<em>` as italics (JATS like `MagtechAbstracts.toJats`), and drops an abstract that is only the title, a citation
  line ("Volume 24, Issue 2, July-December 2026.") or shorter than 100 letters. The kept abstract is stored like a
  layer abstract. Built: a JATS abstract with `abstract_jats_source` FEED (`abstract_source` has a CHECK constraint that
  does not list it); it ranks below every other JATS source and below plain abstract text, is never kept next to plain
  text, is replaced by any other source, and the abstract top-ups treat it as no abstract; a description ending in an
  ellipsis or `[…]` is a teaser, not an abstract. Title: `TitleText.clean`.
- **Item → work.** Type `article`; identifiers DOI, URL (link, and guid when it is a URL different from the link);
  source the route's journal (`journal` scope) or, for `multi`, by ISSN (`prism:issn/eIssn`) else by
  `JournalTitleKey` of the journal name. A `multi` item is stored only when that journal is harvestable (active,
  onboarded CORE/BROAD, not CEASED), as every layer does; an item of a known journal that is not followed is skipped
  (counted), and one of an unknown journal is counted in `layer_unmatched` (ISSN) or a new `layer_unmatched_title`
  (name) as a discovery signal (origin `FEED`, like BLR's).
- **Where a `multi` feed lives** (phase 5): a route whose `source_id` is null (`source_route.source_id` becomes
  nullable, with a check that only `FEED` routes with `scope` `multi` may have none). The scheduler polls such a route
  when it is ACTIVE; the coverage check counts its works under their journals; the admin Routes tab lists it as
  "publisher feed". Phases 1 to 4 need no part of this. Items that are not articles are
  skipped: an editorial or news category (`<category>` "Editorial", "News", "Announcement", "Call for papers", "Event",
  "Obituary", or a title that is such a word alone or before a colon or dash; an erratum, corrigendum or correction notice
  is kept but typed `erratum`), an item without a title or with a placeholder title, an item older than
  `garrulus.first-year`.
- **Known items.** An item whose DOI or URL is already stored gets a `FEED` sighting. It is written (merged through
  `WorksPager.store`) only when it adds something the work lacks: an abstract (then the existing abstract re-resolve
  runs), or a licence. Otherwise no write. Built: a known item is written through the normal ranked upsert every time (a
  `FEED` sighting each time), and a known work with neither DOI nor abstract gets a page read like a new item (below); the
  spec's "never a page request" held only for items with a DOI. This is how Wiley, Taylor & Francis and other
  works that Crossref/OpenAlex brought in without an abstract get one (goal 1); the first sweep over a new feed fills
  them for the items it holds.
- **Page enrichment** (goal 4): a new item without a DOI, or without an abstract and without a DOI, gets one request to
  its link (built: also a known work with neither DOI nor abstract, once in 180 days, `text_lookup` `FEED_PAGE`) for `citation_*`, `DC.*`/`dcterms.*`, `prism.*` and `og:` meta (reusing and generalising
  `MagtechClient.articleMeta`; abstract from `citation_abstract`/`dc.description`, DOI from `citation_doi`/`dc.identifier`,
  PDF link from `citation_pdf_url` stored as `best_oa_url` only when the licence is open). Within the crawling policy;
  at most `garrulus.feeds.page-requests-per-run` (50) per feed run (the rest next run); off per route with
  `"pages": false`. Items with a DOI are not fetched: the merge with Crossref brings the rest. Built: a DOI found on a
  page is dropped when another item of the run carries it or when another work of the journal with a different (or no)
  title key holds it.
- **Polling.** `garrulus.layers.feed-cron` (`0 15 */3 * * *`, UTC): one LIVE job per ACTIVE feed route of a
  harvestable journal, unless one is still queued or running (existing rule). A job is one page: the feed, fetched
  conditionally (ETag/Last-Modified stored on the route, new columns `http_etag`, `http_last_modified`); a 304 ends
  the job DONE with no works. A run that sees an item it already knows does not stop early: feeds are short. Built: the
  body is capped at 20 MB, and new validators are stored only when no item is left wanting its page, so a 304 never
  starves those items.
- **Modes.** ONBOARDING reads the feed once (same as LIVE, origin `ONBOARDING`); BACKFILL is a no-op that marks the
  route backfilled (feeds have no history; a journal's history comes from its other routes).
- **Verification.** `VERIFY_ROUTE` for `FEED`: the URL parses as one of the feed formats and has at least one item;
  for a `journal` feed of a journal that has works, at least one of the newest 20 items (or, with fewer, a third) must
  match a stored work of that journal by DOI, URL or title key, else BROKEN "items do not belong to this journal" —
  this filters a society's news feed and a publisher's all-journals feed offered as one journal's. A journal without
  works passes on the format check alone (admin-added, or an ISSN-less journal). Built: the route is `ACTIVE` at once only
  when its journal is onboarded, else `VERIFIED`, and its one-read onboarding pass (the nightly rollout) onboards the
  journal; scope `multi` is refused until phase 6.
- **Broken feeds.** Not XML or not a feed (an HTML error page with status 200): BROKEN, as Magtech's `NotAFeed`.
  Robots disallow or `search=no`: BROKEN with the reason. 3 runs in a row with zero items while the feed answered:
  `last_error` set (no status change; the coverage check judges yield). Built: one empty answer sets `last_error` "feed has
  no items" at once, and "<n> items share one link and have no DOI: not stored" is set likewise; both survive a 304.

### Feed discovery

A task `DISCOVER_FEEDS {"sourceId":n}` (BACKFILL priority; key `discover-feeds:<id>`) **for followed (CORE/BROAD)
journals only**: the M6b rule stands that nothing is fetched from a candidate's own site before an admin promotes it.
It is enqueued once for every followed journal after deploy (a sweep task in batches, like `LINK_SOURCE`), on
promotion (with the PENDING routes' verification), after `IDENTIFY_SOURCE` of a followed journal, and monthly for
followed journals without a `FEED` route that is ACTIVE/VERIFIED/PENDING. A task for a journal that is not (or no
longer) followed ends DONE without a fetch. Steps, first
hit wins per kind:

1. **Publisher templates** (`indexer/src/main/resources/feed-templates.tsv`: match on homepage host or publisher, a URL
   template with `{issn}`, `{eissn}`, `{eissn_nohyphen}`, `{homepage}`, `{path0}`; reviewed by hand, each line
   checked live once when added). Start set from the sample: Wiley (`onlinelibrary.wiley.com/feed/{eissn_nohyphen}/most-recent`),
   Taylor & Francis (`tandfonline.com/feed/rss/{code}`, code from the homepage path), MDPI (`mdpi.com/rss/journal/{slug}`),
   Pensoft (`<sub>.pensoft.net/rss.php`), OJS (`{journal base}/gateway/plugin/WebFeedGatewayPlugin/rss`, RSS 1.0,
   preferred over `rss2` and `atom` because it carries `prism:doi`, ISSN, pages and licence), Eco-Vector,
   Sinaweb (`ju.rss`), Blogger (`/feeds/posts/default`), J-STAGE (the J-STAGE layer instead), Magtech (the Magtech layer
   instead). The builder extends the list from the 2,216 followed journals' homepage hosts (most frequent hosts first).
2. **Homepage autodiscovery.** Fetch the journal's homepage (within the crawling policy) and collect
   `<link rel="alternate" type="application/rss+xml|atom+xml|rdf+xml">`; on WordPress also `/feed/` only when step 3
   accepts it (WordPress feeds are usually society news).
3. **Check and choose.** Each candidate is fetched and checked as `VERIFY_ROUTE` does (format, items belong to the
   journal). Among the passing ones prefer the one whose items carry DOIs, then abstracts, then the most items. The
   winner becomes a `FEED` route, origin `DISCOVERED`, verified at once (it was just checked). It is **ACTIVE** at once
   only when its journal is already onboarded (the live crons harvest onboarded journals only), and a feed's onboarding
   pass is the same single read as a live run, so such routes skip the nightly rollout (which admits 20 routes a night
   and would take more than 100 days for 2,216 feeds; most followed journals are onboarded). For a journal not yet
   onboarded the route is VERIFIED, and its one-read onboarding pass (the nightly rollout) onboards the journal.
   `VerifyRouteHandler.passed()` gets the same rule for `FEED` routes added by an admin. The other new layers (Zenodo,
   DataCite, J-STAGE) keep the rollout: their
   onboarding pass reads 120 days.
- **Homepage.** Discovery needs the journal's homepage: a new column `source.homepage` (full URL), filled from
  OpenAlex `homepage_url` (seeding and `IDENTIFY_SOURCE`; today only its host is kept), DOAJ's homepage, a user's
  registration URL, and the admin. The monthly seeding never overwrites an admin-set homepage.
- **Registration hints.** `JournalPage` (registration by URL) already turns an OJS generator meta into an OAI hint; it
  also turns `rel=alternate` feeds into `FEED` route hints (PENDING, verified on promotion as today).

### Journals without ISSN or OpenAlex id

- **Admin add:** `POST /api/admin/sources` accepts a third form `{"title","homepage","tier","route":{"layer","config"}}`
  (title and homepage required, route optional): `ADD_SOURCE` creates the journal (origin `MANUAL`), stores the route
  PENDING (origin ADMIN) and, for CORE/BROAD, verifies it. A journal with the same title key and homepage host is a 409.
  The Journals page form gets "no ISSN" with the homepage and route fields.
- **Identity and folding.** Such a journal has no identity key; `SourceFold` never folds it automatically. When an
  ISSN is added later (below) the normal identify-and-fold path runs.
- **ISSNs later:** `PATCH /api/admin/sources/{id}` accepts `addIssns`/`removeIssns` (normalised; an ISSN held by
  another journal is a 409 naming it) and `homepage`; adding an ISSN enqueues `IDENTIFY_SOURCE`.
- **Registration by URL** that finds no ISSN but a route hint (feed, OAI, Zenodo community link) now offers an ISSN-less
  candidate (title from the page) instead of `NO_ISSN_FOUND`; identity for the duplicate check is title key plus
  homepage host.
- **Onboarding.** Unchanged rule: a followed journal without an OpenAlex id is onboarded by its route's onboarding pass;
  without a route and without an ISSN there is nothing to onboard (no Crossref pass) and the admin page says so.

### Repository layers

All three are route layers (config per journal), use the existing modes, and place works in the route's journal.

- **`ZENODO`.** Config `{"community":"zoonova"}` or `{"query":"custom_fields.journal\\:journal.title:\"Faunitaxys\""}`
  (both allowed together). Zenodo records API (anonymous, 25 per page, newest first, `created` window as BLR does;
  `resource_type.type:publication` subtypes article/publication-article). Work: DOI (the record's own DOI, or an
  external article DOI in its related identifiers when one is `isIdenticalTo`/`isVersionOf`), `ZENODO` id, title,
  creators, `publication_date`, description (HTML abstract, same cleaner as feeds), licence (`metadata.license.id`), journal
  volume/issue/pages from `custom_fields.journal:journal`. Verification: the query returns at least one record.
  BLR is unchanged; a Zenodo route on a journal also in BLR merges by DOI.
- **`DATACITE`.** Config `{"prefix":"10.57800"}` or `{"client":"cse.oxtiat"}`, optional `"query"` (e.g. a container
  title) and `"types"` (default `JournalArticle,Text`). DataCite REST API `/dois` with cursor paging, `updated`
  window. Work: DOI, titles (with `lang`), creators, `publicationYear`/`dates` (Issued), descriptions (Abstract),
  `rightsList`, container volume/issue/pages, subjects ignored. Verification: at least one record.
- **`JSTAGE`.** Config `{"cdjournal":"jjse"}`. J-STAGE WebAPI search (`service=3`, `cdjournal`, `pubyearfrom`;
  Atom, keyless; page size as the API allows). Work: DOI (JaLC), `JSTAGE` id, `URL` (article link), titles in English and Japanese
  (Japanese as ORIGINAL `work_text` when the English is the parallel, as Magtech does), authors, volume, issue, pages,
  year. The WebAPI has no abstracts (builder verifies): a new item without one gets one request to its article page for
  `citation_abstract` / the abstract block, within the crawling policy (J-STAGE pages allow it per their robots.txt —
  builder verifies). J-STAGE asks to be told before commercial use; Garrulus is not commercial (noted in the ADR).

### PDF content route

- **Where the PDF link comes from** (amended by Markus, 2026-12-10: "fetch PDFs through any route, not just a few
  selected"): every layer and content route that sees a PDF link records it as a **candidate** in `work_pdf_link`
  (work, URL normalised by `WebUrls`, `origin`, `first_seen`, `last_try`, `outcome`; one row per work and URL):
  - OpenAlex: `pdf_url` of every location (not only `best_oa_location`), with the location's licence;
  - Crossref: `link[]` entries with `content-type` `application/pdf` (any `intended-application`);
  - OAI: `dc:identifier` / `dc:relation` values that are PDFs, and OJS galley links (`…/article/download/…`);
  - Europe PMC: `fullTextUrlList` entries with `documentStyle` `pdf`;
  - feeds (enclosure, `<a href>` to a PDF), page meta (`citation_pdf_url`, read by feed, Magtech and J-STAGE page
    reads), Zenodo record files (`application/pdf`), DataCite `contentUrl`, J-STAGE article PDF links.
  `best_oa_url` keeps its meaning. A layer adds candidates through one writer (`PdfLinks.add`), never fetches them.
- **Landing-page fallback** (Markus, 2026-12-10: yes): a work with a DOI and no candidate gets its DOI resolved
  (`https://doi.org/<doi>`, redirects followed under the crawling policy) and its landing page read (`ArticlePages`) for
  `citation_pdf_url`; a link found becomes a candidate (origin `LANDING`). Each work at most once in 180 days
  (`text_lookup` `PDF_LANDING`). Its own switch `garrulus.content.pdf.landing.enabled` and daily cap
  `garrulus.content.pdf.landing.daily-cap`. It skips a landing host with a recorded TDM reservation or `search=no`
  (no PDF could be fetched there). **Live works only at first**: works of origin `BACKFILL` get the candidates their
  sources named, not the fallback; whether the fallback works through the backfill, site by site, is decided after a
  month of live numbers (found rate per host).
- **Order of trying:** candidates with an open licence first, then repository copies (PMC, Europe PMC, Zenodo,
  institutional repositories: hosts that are not the DOI's landing host), then the publisher's site; the step stops at
  the first body that is a PDF. A 403, a bot challenge or an HTML answer is "no PDF" for that candidate (recorded in
  `outcome`), not an error. A host that refused `garrulus.content.pdf.host-refusals` (5) PDF requests in a row is skipped
  for 30 days (`crawl_host`).
- **When:** a new step `PDF` in `RESOLVE_CONTENT`, after every structured route (JATS, TEI, Europe PMC, OAI JATS,
  Pensoft) and before the institutional route, only for a work with a PDF candidate (or a DOI for the landing-page fallback) and no full text. Free routes only;
  it obeys the crawling policy (robots.txt, delays, `search=no`). **A PDF is never fetched from a site with a TDM
  reservation** (`tdm-reservation: 1`, or a robots.txt / `Content-Signal` opt-out): the EU text-and-data-mining
  exception Garrulus relies on (DSM Directive Art. 4) does not apply where the rightholder has reserved TDM in a
  machine-readable way, and keeping closed PDFs rests on that exception (below). At most `garrulus.content.pdf.max-bytes` (100 MB) per file, `application/pdf` or a
  body starting `%PDF-`; a daily cap `garrulus.content.pdf.daily-cap` (5,000) to start.
- **Store the PDF, always** (Markus), in two separate trees of the blob store so the closed ones can be removed at
  once if that is ever required (Markus, 2026-12-09):
  - `pdf-open/<sha256 prefix>/<sha256>.pdf` for a work whose licence is open (`LicencePolicy`);
  - `pdf-closed/<sha256 prefix>/<sha256>.pdf` for every other work: never served, never linked, not under any path
    the web app reads; only the indexer reads it (GROBID re-conversion). Kept under DSM Art. 4(2) ("reproductions …
    may be retained for as long as is necessary for the purposes of text and data mining"): the purpose is mining names
    again when GROBID or the finder improves. Fetched only where no TDM reservation exists (above).
  - A `work_pdf` row per work: URL, sha256, bytes, `store` (`OPEN`/`CLOSED`), fetched, licence at fetch time. Written
    once, deduplicated by hash within a tree. A licence that becomes open later moves the file to `pdf-open` (the
    licence refresh that already exists triggers it); one that stops being open moves it to `pdf-closed`.
  - **Removal** of all closed PDFs (emergency only) is deleting the `pdf-closed` folder on the NFS by hand; Garrulus has
    no task for it (Markus, 2026-12-10). The rows stay, a missing file is never an error, and the works keep their TEI
    and names as derived data and are not fetched again. A site's later TDM reservation also
    removes that site's closed PDFs (the crawling policy records it; a weekly sweep purges them).
  - **GROBID's TEI is kept too** (Markus, 2026-12-10), so reprocessing never waits on GROBID or the network: next to
    each PDF, `<sha256>.<grobid version>.tei.xml.gz` in the same tree (a closed PDF's TEI is closed, derived from it on
    the same legal basis, and goes with the folder). A work with a stored PDF never downloads it again; with the TEI of
    the current GROBID version it skips GROBID and only converts the TEI. A new GROBID version re-runs nothing by
    itself: the admin task `PDF_REGROBID` re-converts stored PDFs on purpose (e.g. when a version reads PDFs clearly
    better).
- **Growth limit** (Markus, 2026-12-09: GBIF's NFS has room, 2 TB confirmed and up to about 5 TB is fine):
  `garrulus.content.pdf.max-store-bytes` defaults to off (no cap); when set and the PDF trees reach it, the PDF step
  defers instead of fetching (one admin notice `PDF_STORE_FULL`). The admin Status page shows the size and count of both
  trees and the growth over the last 30 days; raise it with Markus as the store nears 5 TB.
- **Convert:** GROBID (`processFulltextDocument`, the existing `GrobidPdfClient`) → TEI → the existing TEI-to-document
  conversion → `FIND_NAMES`. The TEI is stored too (small; it is what a GROBID upgrade replaces). The work's text level
  becomes `FULLTEXT`; full text is served only for an open licence, as today. GROBID down: the task is deferred 30
  minutes without an attempt (as the institutional route does). `REPROCESS_PDF {"grobidVersion"…}` (later) re-converts
  the stored PDFs after a GROBID upgrade without fetching anything.
- **GROBID in production:** a GROBID service on the garrulus VM (the lightweight CRF image, about 4 GB of memory),
  bound to 127.0.0.1, `GARRULUS_GROBID_URL`; without it the step is off (one WARN) and works keep their abstract level.
  Deploy step for Markus (production infrastructure).

### Data from the research

- The endpoints and configs are listed in `docs/research/2026-12-09-journals-without-openalex.md` ("Structured
  routes found") and its TSV. `routes-seed.tsv` gets the routes the research verified (OAI: Erforschung biologischer Ressourcen der Mongolei,
  Nemus, Malta bulletin, Cainozoic Research and Gorteria via natuurtijdschriften.nl with a `dc:source` filter
  (new OAI config `"sourceFilter"`, a regex on `dc:source`), ARC, Biologia Serbica; Zenodo: ZooNova, Faunitaxys,
  Cactologia, Iberus, Cathaica, Basteria, Zoolentia, Geomare Zoologica and the other Zenodo journals; DataCite:
  PalmArbor, Ephemera, Klapalekiana, Bull. Soc. Herp. France; J-STAGE: Japanese J. Systematic Entomology, Venus, Acta
  Phytotax. Geobot., Edaphologia, Bull. NMNS A; feeds: Giornale italiano di entomologia, Ephemera, Richardiana, Suara
  Serangga Papua, Botanicheskii Zhurnal, Taxonomy and Biosystematics). ISSN-less journals among them are added first
  through the admin API (the seed file matches by ISSN, so ISSN-less routes go in by the admin API, a one-off script).
- The 14 corrected ISSNs go in by the new PATCH: Biologija 2029-0578, JIHS 3021-1182, Russian J. Zoology 3034-5456,
  IJNLS 2602-2397, Sist. Zametki Tomsk 2076-4103, Papéis Avulsos de Zoologia 1807-0205, Microbiology 0026-2617, Historia
  naturalis bulgarica 2603-3186, Papahou 3021-3576, Studies and Reports 1805-5648, Venus 1348-2955 / 2189-7697, Acta
  Phytotax. Geobot. 1346-7565 / 2189-7042, Koleopterologische Rundschau 2960-4591, Ephemera 3077-8549.
- Each is a production write: done with Markus's go-ahead, after deploy.

### Coverage, health and the admin pages

- `FEED`, `ZENODO`, `DATACITE`, `JSTAGE` are layers of the coverage check like OAI (journals with an ACTIVE route of
  the layer) and appear in layer health, contribution and the Routes tab. The contribution table (first-found per
  layer) is the measure of goal 1: the share of LIVE works `FEED` finds first, and the hours it gains (new: median
  hours between a work's first `FEED` sighting and its first Crossref/OpenAlex sighting, per day, on the Status page).
- The Routes tab and a journal's page show the new layers with their config fields, the opt-out and the last 304/200.

## Phasing (each phase deployable on its own)

1. **Policy and identity:** crawling policy (robots.txt, delays, opt-outs, conditional GET), `URL` scheme,
   `source.homepage`, ISSN-less journals (admin), `addIssns`/`homepage` PATCH. Then the ISSN corrections go in.
2. **`FEED` layer** with admin-added routes, verification, polling, page enrichment; the feeds of the research.
3. **PDF content route** (GROBID on the VM, PDF store, PDF candidates from every layer and route, the landing-page
   fallback for live works; amended 2026-12-10).
4. **Feed discovery** (templates, autodiscovery, choice), registration hints, the first sweep over the followed
   journals; the hours-gained measure.
5. **`ZENODO`, `DATACITE`, `JSTAGE`** and the research's routes; OAI `sourceFilter`.
6. **Publisher-wide feeds** (`multi` scope, unmatched titles as a discovery signal).

## Constraints

- Free by default: none of these services is paid or metered; nothing needs a key.
- Two apps, one database, `web` makes no outbound request except the existing route-config DNS check.
- The `PublicHost` SSRF rules apply to every new URL in a route config (as `RouteConfigCheck` does for `base`/`site`):
  `url` (FEED) is checked the same way; Zenodo, DataCite and J-STAGE use fixed service base URLs.
- New schema changes are `V14`… migrations; never edit V1.
- Full text only for open-licensed works; feeds and pages give metadata and abstracts.

## Builder questions settled (2026-12-09)

A builder check of this design raised seven questions; six are settled in the text above as the author's calls:
discovery only for followed journals (M6b rule), feed routes ACTIVE without the rollout (built: only for an onboarded journal, else VERIFIED and onboarded by the one-read
rollout pass), where `multi` feeds live and
which of their items are stored, known items written when they add an abstract or licence, the weak same-journal `URL`
match (and OAI emitting `URL`), and the route configs now in the research document. The seventh, what an opt-out does, was Markus's (see "Decisions of Markus").

## Decisions of Markus

1. Opt-outs (2026-12-09): as proposed, see "Crawling policy". Confirmed again after the Art. 4 question: metadata and
   abstracts are harvested and mined for names in all cases, also from sites with a TDM reservation ("keep mining
   abstracts in all cases"); only PDFs are never fetched from such sites (see "PDF content route").
2. PDFs (2026-12-09): fetched and always stored, the PDF being the true source; closed-licence PDFs kept too, in a
   separate tree that can be removed at once, as far as EU law supports it (Art. 4: no TDM reservation, retained for
   mining). Storage (2026-12-09): GBIF's NFS has room, 2 TB confirmed and up to about 5 TB is fine, so the store has no cap for now
   (`garrulus.content.pdf.max-store-bytes` off, the size reported on the Status page); raise the limit with Markus as it
   nears 5 TB.

## Left to the builder

- The exact layer ranks of the new layers (within the rule given), the feed cron minute, page and batch sizes.
- The normalisation details of `URL` and the abstract cleaner's patterns, tested on the stored sample feeds
  (`$TMPDIR/feeds` of 2026-12-09, to be copied into test resources: they are public feeds; keep only a few items each).
- Which publisher templates beyond the start set, by frequency of homepage hosts among followed journals.
- Admin UI layout for the new route forms.

## Later

- Faster than 3 hours for publishers that support WebSub (`rel=hub`).
- M6e per-site HTML adapters.
