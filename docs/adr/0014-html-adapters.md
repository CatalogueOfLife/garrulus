# ADR-0014: Per-site HTML adapters as a harvest layer

Date: 2026-12-10. Status: accepted.

## Context

M6e (design: `docs/superpowers/specs/2026-12-10-m6e-html-adapters-design.md`; research:
`docs/research/2026-12-09-html-adapter-sites.md`, 20 journals tested on 2026-12-09). Some journals that matter for new
names publish only on their own web pages: no Crossref, OpenAlex, feed, OAI-PMH or DOI deposit worth harvesting.
Markus expects 10 to 15 such journals over time, added in code whenever the need is seen. This ADR records what was
built and the rulings made on the way, which override the spec and the plan where they differ. Configuration is in
CLAUDE.md ("HTML layer") and is not repeated here. The dev check is `docs/m6e-dev-check.md`.

Binding constraints, from ADR-0013 and unchanged: free only, every request through `PoliteHttp` under the crawling policy
(robots.txt, delays, `search=no`, TDM), the User-Agent stays `Garrulus/<version> (+https://www.catalogueoflife.org)` and
is never a browser's, a refusal is never worked around, expand-only migration (**V22**, `web` deployed with it).

## Decisions

### Code adapters on a shared framework, not a template language

- **One small Java class per journal** (`SiteAdapter`, a Spring bean in `layer/html/sites`) on a shared toolkit
  (`layer/html/kit`: CSS-selector grouping, sibling groups and text segments, author, page and date helpers in several
  locales, partial dates, RIS, inline JSON, charset and BOM handling). The framework (`HtmlLayer`, `HtmlVisit`) owns
  scheduling, the crawling policy, change detection, state, breakage checks and the hand-over to works and PDF
  candidates; an adapter says where the issues are, what an entry is and which fields to take.
- Rejected: a generic engine driven by a per-journal spec (YAML or a fluent description). It would have to anticipate every
  variant the research found (sibling groups, text segments, inline JSON, RIS, sequential probes) and each unusual site
  would change the engine; the "100% templating" is not needed for 10 to 15 journals. Also rejected: no framework, one
  layer per site (scheduling, policy and breakage handled 10 to 15 times).
- A new journal is a code change and a deploy, which matches how journals will be added. An adapter never builds an HTTP
  client: it reads through the `SiteContext` of the visit, so the policy cannot be forgotten. Adapters ship with **no
  routes** and nothing seeds them: every first fetch of a site is a deliberate admin act after a live look
  (`docs/m6e-dev-check.md`). The route config is `{"adapter":"<id>"}` and an optional `"base"`; `web` checks only the form of
  the id, so an unknown id is found by `VERIFY_ROUTE`.

### The layer and its ranks

- `Layer.HTML(5, 5)` ranks **equal last with `FEED`** (the later record wins the group): it fills gaps and every
  structured layer wins a field it has. Where a journal also has an OpenAlex id, OpenAlex wins the bibliographic fields
  and the adapter mainly adds abstracts, PDF links and the works OpenAlex lacks (BJE: months ahead of BLR). Intended.
- Its JATS abstract source is `HTML`, ranked 1 ("any other source"): these are the publishers' full abstracts, not
  teasers, so they replace a feed's abstract and are replaced only by Crossref's. No migration for it. Both rows are in
  `docs/merge-ranks.md` (`MergeRanksDocTest`). Provenance label "Journal website".
- Entries become works of layer `HTML` with identifiers DOI and `URL` (the article URL). **An entry without DOI, article URL
  and PDF URL is not stored** (Ruling 7): the composite key (volume, first page, first author) is only the framework's
  state key; a work stored under nothing but it would be inserted again on every visit. A PDF URL is the work's `URL`
  identifier only when there is neither DOI nor article URL. Bishop's entries are found again by their PDF. A citation-only
  site (Xenophora) would need a synthetic identifier designed then.
- No licence is set: all five sites are rights reserved, their full text is closed (spool, purge; PDFs in `pdf-closed`
  through the PDF route, `PdfCandidate` origin `HTML`); only titles, abstracts, derived data and snippets are kept.
  Bishop and BJE have no abstracts, their value depends on the PDF route being switched on on the VM.
- **Title italics are out of scope**: titles are stored cleaned by `TitleText.clean`, as for every layer. Keeping them for
  the finder is a cross-cutting change (a column or `work_text` variant, `WorkUpsert`, the converter, a finder
  `configHash` change and a reprocess, Crossref titles too) and a separate piece of work. Abstract italics are kept (JATS
  through `FeedAbstracts.toJats`).

### State, visits and breakage

- **State (V22)**: `html_route` (listing count, last visit, last new issue, failed visits) and `html_issue` (issue key, entry
  key to content hash, candidate keys the adapter could not parse), cascading from `source_route`. An entry whose hash is
  unchanged writes nothing.
- **A visit is one job.** LIVE does nothing (no request) before the UTC day `revisit` after the last visit (Ruling:
  by day, so a daily cron does not slip every revisit one tick). It reads the newest `reread` issues and the issues
  listed above the topmost one the route holds that it does not hold; an issue below it that it does not hold is history,
  which only BACKFILL reads (the first review of the visit logic found that a LIVE visit treating every unknown listed
  issue as new reads the whole archive on the first visit after onboarding and corrupts `last_new_issue`). ONBOARDING
  reads the newest issue and those dated within the last 120 days; BACKFILL every unread issue from
  `garrulus.first-year`, undated ones too. The page budget (`garrulus.html.pages-per-run`) counts requests for issue
  pages and what they follow, not the listing re-read by each page (Ruling 9: else a small budget would never read an
  issue); the job continues at the next issue (the position is JSON, Ruling 8: a last page needs the earlier pages'
  failure and freshness).
- **Change detection**: the listing is read conditionally only where the site has a usable validator: Bishop (a static
  file with a strong ETag) reads it with `ctx.listing`, a 304 ends the visit. The other four read it as a page, because
  their issues grow while the listing stays equal (Ruling 12) and their servers give no usable validators. Every page is
  cached for the visit, so a cumulative page that is listing and pseudo-issue at once costs one request (Ruling 2).
- **Expectations** (`Expectations`, per adapter): minimum entries, titles on every entry, author and link fill, a parse
  rate over new candidates, an entry-key pattern, the listing count never decreasing, and a cadence for the quiet notice.
  A failed check on a page that answered 200 stores nothing of that issue. Parse rate is 0.9, Taiwania's 0.95; Acta Musei
  Moraviae was first set to 1.0 and one stray title-less `li` in an issue of five or more would have broken the route
  (Ruling 13).
- **Breakage**: the first failed visit sets the route's `last_error` and clears the listing validators (the next visit
  must not be answered 304); the second failed visit in a row makes the route BROKEN and writes the admin notice
  `HTML_ADAPTER_BROKEN`. A failed listing check keeps the old listing count, so the next visit is held to it as well
  (Ruling 10). A **passing `VERIFY_ROUTE` resets `html_route`** (listing count, failed visits), otherwise a site that
  truly dropped issues would fail forever; the admin's ACTIVE override does not. A **BACKFILL never breaks the route**: it
  only sets `last_error`, because old issues may be laid out differently (Ruling 11). HTTP-level changes (403/406, a
  challenge page, TLS failure, robots.txt or a TDM reservation appearing) follow the existing rules: a refusal of the
  crawling policy makes the route BROKEN with the reason, an unreadable robots.txt defers as an outage.
- **Quiet check** (`HTML_ADAPTER_QUIET`, one notice a month per route): no new issue within 1.5 times the adapter's cadence.
  Ruling 14: a visit that stores at least one entry key **new to its issue counts as fresh**, like a new issue. The
  cumulative pages (Bishop's one page, BJE's year page, Acta Musei Moraviae's and Koleopterologische Rundschau's current
  issue) grow in place, so counting only new issue keys would have sent Bishop a notice every month after 18 months and BJE
  one every autumn. Cost: a site that churns its keys never looks quiet.
- **`VERIFY_ROUTE`**: `HtmlLayer.verify` is a dry visit (Ruling 1): the adapter exists, the listing reads and is not
  empty, the newest issue yields entries that pass the expectations. Nothing is stored. No `FeedCheck`-style belonging check
  is needed: the adapter is written for that journal.

### The five adapters

| Id | Journal | Pattern |
|---|---|---|
| `kr-coleoptera` | Koleopterologische Rundschau | listing, volume page with one `article` per paper, heading split by regex, PDF, abstract |
| `taiwania` | Taiwania | inline-JSON issue list, issue page, per-article RIS (Airiti DOI, italics, abstract) |
| `amm-biol` | Acta Musei Moraviae, Sci. Biol. | archive tiles, issue page with one `li` per paper, PDF, full abstract |
| `bishop-op` | Bishop Museum Occasional Papers | one cumulative page, text segments, ETag, PDF as key |
| `bje` | Belgian Journal of Entomology | year pages from the home page's menu, `h3` sibling pairs, PDF only |

Not built and not to be fetched: Australasian Journal of Herpetology (406), Folia Conchyliologica (403), Zoological
Systematics (403), because a site that refuses automated clients is never fetched by another User-Agent or any other
workaround; Entomotaxonomia (the platform reserves TDM) and ZOBODAT (before the agreement); Studies and Reports (an
incomplete TLS chain, verification is never switched off); whole-issue-PDF sites and JavaScript-only sites (Google
Sites). The next adapters (Die Orchidee, Avonia, Palaeontos) are decided per need.

## Consequences

- A journal's route goes PENDING, `VERIFY_ROUTE`, VERIFIED or ACTIVE, and through the nightly rollout's onboarding pass like
  every route layer; the journal's tier (CORE or BROAD) is set by Markus as for any journal.
- Test fixtures in this public repository are synthetic: the real sites' element structure with invented titles, authors
  and abstracts. A live read of each site is a dev-check step with Markus's go-ahead; the adapters' selectors are as
  tested on 2026-12-09 and nothing was fetched while building.
- Known limits (from the reviews): a base without a trailing slash loses its last path segment on a relative resolve
  (adapters resolve absolute paths); one RIS 4xx/5xx fails its issue page (Taiwania's daily re-read asks about 25 to 30
  RIS files); Bishop papers without a "published online" date are skipped silently; a PDF href with an unencoded space
  drops its entry; `Markup`'s italics keep inner whitespace; a held key leaving the listing mid-visit falls back to the
  window rule; an entry only found by its composite key counts as parsed in the expectations but is not stored.
