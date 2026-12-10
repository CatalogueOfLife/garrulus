# M6e: per-site HTML adapters — design

Date: 2026-12-10. Status: draft for Markus's approval. Follows M6d (`2026-12-09-m6d-feeds-and-reach-design.md`, ADR-0013),
whose crawling policy, `URL` identifier, item model, `ArticlePages` and PDF content route it builds on. Research:
`docs/research/2026-12-09-html-adapter-sites.md` (20 journals without API, feed, OAI-PMH or DOIs; selectors and patterns
tested 2026-12-09).

## Intent

Some journals that matter for new names (new species, nomenclatural notes) publish only on their own web pages: no
Crossref, no OpenAlex, no feed, no OAI. Garrulus should still follow them. Markus expects **10 to 15 such journals over
time ("2 or 3 handfuls"), added in code whenever the need is seen**, on a common framework. No external tools, no
admin-editable templating language, no attempt to cover every site with configuration.

Success: an adapter for a typical site is a small Java class plus a test fixture; its articles arrive as works like any
other layer's, their PDFs go through the PDF content route, and a site that changes its layout is noticed within days
instead of silently yielding nothing.

## Goals

- A harvest layer `HTML` whose routes name an adapter: `{"adapter":"<id>"}` plus adapter-specific settings.
- A toolkit that makes the recurring patterns of the research short to write.
- Change detection, breakage detection and state handled by the framework, not per adapter.
- The first five adapters (research's "best suited"): Koleopterologische Rundschau, Taiwania, Acta Musei Moraviae
  (Scientiae Biologicae), Bishop Museum Occasional Papers, Belgian Journal of Entomology.

## Non-goals

- A declarative adapter language (YAML or a Java DSL interpreted by a generic engine). Rejected with Markus: approach B.
- Admins adding adapters without a deploy.
- Splitting whole-issue PDFs into articles (International Rock Gardener, Beiträge zur Araneologie, Sandakania, HKEB,
  Beetles World): its own problem, later if ever.
- JavaScript rendering or a headless browser (Boletín Nakari, Google Sites/Drive).

## Anti-goals (a failure even if it works)

- Fetching a site that refuses automated clients, by a browser User-Agent or any other workaround: Australasian Journal
  of Herpetology (406), Folia Conchyliologica (403), Zoological Systematics (403). Only with the owner's consent.
- Fetching a site that reserves TDM (Entomotaxonomia's platform) before clearance; ZOBODAT before the agreement.
- Switching TLS verification off (Studies and Reports' incomplete chain).
- An adapter that silently returns nothing for months after a redesign.
- Storing a name that does not point at source text (unchanged ground rule).

## Constraints

- Every request through `PoliteHttp` under the crawling policy (robots.txt, crawl delays, `search=no`, TDM reservations
  incl. `tdmrep.json` for PDFs), User-Agent unchanged, never a browser UA.
- Free only. No keys.
- None of the first sites has an open licence: their full text is closed (spool, purge; PDFs in `pdf-closed`), only
  titles, abstracts, derived data and snippets are kept, as for every closed work.
- Test fixtures in this public repository: these sites are all rights reserved, so fixtures are **synthetic pages with
  the same element structure and invented text** (the M6d rule); a live check per adapter (dev check, with Markus's
  go-ahead) confirms the real page still matches.
- Schema changes as new migrations (V22 onward). `docs/merge-ranks.md` updated in the same commit as `Layer`.

## Approaches considered

- **A. One small Java class per journal on a shared toolkit** (chosen by Markus, 2026-12-10). The framework does
  scheduling, policy, change detection, state, breakage checks and the hand-over to works and PDF candidates; an adapter
  says where the issues are, what an article entry is and which fields to take, using helpers. Each new journal is a
  code change and a deploy, which matches how journals will be added.
- **B. A generic engine driven by a per-journal spec** (YAML, or a fluent Java description). Less code per journal, but
  the engine must anticipate every variant the research found (sibling groups, text segments, inline JSON, directory
  listings, sequential probes); each unusual site changes the engine. Rejected: the "100% templating" Markus does not
  need.
- **C. No framework, each site its own layer.** Rejected: duplicates scheduling, policy and breakage handling 10 to 15
  times.

## Design

### The layer and its routes

- `Layer.HTML(5, 5)`: ranks with `FEED` (fills gaps; every structured layer wins a field it has). The adapter's JATS
  abstract source is `HTML`, ranked 1 ("any other source", replacing a feed's teaser, replaced by Crossref's), because
  these are the publisher's full abstracts. `docs/merge-ranks.md` gets both rows.
- A route `HTML` with config `{"adapter":"<id>", …}`; the adapter id must exist in the indexer (the admin endpoint
  checks it against the adapter list `web` reads from a shared registry in `store`, or simply validates the string's form
  and lets `VERIFY_ROUTE` fail an unknown id: builder's call). Optional settings per adapter (e.g. a base URL) live in
  the same config.
- Journals: most first sites have an ISSN (KR, AMM, BJE, Bishop, Taiwania); those without are added with the ISSN-less
  admin form (M6d) and get their route there. The route goes PENDING → `VERIFY_ROUTE` → VERIFIED/ACTIVE and the usual
  rollout onboarding pass, like every route layer.
- Switch `garrulus.layers.html.enabled` (default true), cron `garrulus.layers.html-cron` (default daily, `0 0 7 * * *`
  UTC), behind the harvest switch, `HARVEST_HTML` jobs through `LayerHarvestHandler` with a type limit
  (`HARVEST_HTML=2`).

### The adapter contract

```java
public interface SiteAdapter {
  String id();                                   // "kr-coleoptera", the route config's adapter
  Duration revisit();                            // how often the listing is read (weekly for most; daily for Taiwania)
  List<IssueRef> issues(SiteContext ctx);        // the listing: issue links, newest first, with a stable key
  int reread();                                  // how many of the newest issues are read again each visit (growing issues)
  List<Entry> entries(SiteContext ctx, IssueRef issue);   // the articles of one issue (may follow links per entry)
  Expectations expect();                         // breakage thresholds (below)
}
```

- `IssueRef(key, url, label, @Nullable LocalDate date)`; `Entry` carries title (with `<i>`/`<em>` kept in the entry; the
  stored title is cleaned by `TitleText.clean` like every layer's, see "Calls made"), authors,
  pages, volume/issue, date (full or partial), abstract (HTML, italics kept), DOI, article URL, PDF URL, language hint
  and a stable entry key (DOI > article URL > PDF URL > (volume, first page, first author)).
- `SiteContext` gives the adapter only policy-checked fetching (`page(url)` → a parsed document, `text(url)`,
  `conditional(url)`), the route config, and the helpers. An adapter never builds an HTTP client.
- Pattern B sites (one cumulative page: Bishop Museum, BJE per year, Xenophora) implement `issues` as one pseudo-issue
  (the page) and the framework's diff by entry key does the rest.

### The toolkit (shared helpers)

- HTML parsing with CSS selectors (jsoup, new dependency; `:has()`, child combinators for unclosed `<li>`), attribute
  extraction, absolute URLs.
- Grouping: element per entry, **sibling groups** from a start marker to the next (Taiwania, BJE, Avonia dt/dd), and
  **text segments** split at `<br>` around an anchor (Bishop Museum).
- Regexes with named groups on a field or segment, with the hit rate counted per run.
- Field helpers: author splitting (`,`, `&`, `and`, `y`, `und`; caps and initials kept), page ranges, issue labels
  ("Vol. 21, No. 2, 2025"), dates in several formats and locales (en, de, es, fr, zh; partial dates), markup cleaning
  that keeps only `<i>`/`<em>` (the finder uses italics), forced charset and BOM stripping (Palaeontos declares utf-16 and
  is UTF-8), RIS parsing (Taiwania), the existing `ArticlePages` for citation_* meta pages, and inline-JSON extraction
  (regex then JSON).

### Framework behaviour

- **Visit**: per route, at most once per `revisit()`; read the listing (conditional GET where the site has ETag or
  Last-Modified, stored as for feeds in `source_route.http_etag/http_last_modified`); new issue keys plus the newest
  `reread()` issues are read; entries become `HarvestedWork` (layer `HTML`, identifiers DOI and `URL` for the article
  URL; an entry without article URL and DOI gets its PDF URL as its `URL` identifier, so it can be found again) with
  `PdfCandidate`s (origin `HTML`, the work's licence) for the PDF route.
- **State**: the issue keys read and their entry-key fingerprints are kept per route (a small table, `html_issue`: route,
  issue key, label, first seen, last read, entry count, fingerprint). An issue whose fingerprint is unchanged writes
  nothing. Seen entries are not re-stored unless their fields changed.
- **Modes**: `ONBOARDING` reads the listing and the newest issues back to 120 days (as other routes); `BACKFILL` reads
  every issue of the listing back to `garrulus.first-year`; `LIVE` as above. Page budget per job
  (`garrulus.html.pages-per-run`, 50) with continuation, so a large archive spreads over several jobs.
- **Expectations and breakage** (`Expectations`): minimum entries per issue, required-field fill rates (title 100 %,
  authors ≥ 90 %, PDF or link ≥ 90 % when the adapter says it has them), regex hit rate ≥ 95 % on new entries, entry-key
  format, listing count never decreasing, cadence (no new issue within 1.5 × the adapter's stated interval, a notice only).
  A failed check on a page that answered 200 stores nothing from that issue, sets the route's `last_error` and, the
  second time in a row, marks the route BROKEN and writes an admin notice (`HTML_ADAPTER_BROKEN`). HTTP-level changes
  (403/406, a challenge page, TLS failure, robots.txt or a TDM reservation appearing) follow the existing route rules
  (BROKEN with the reason, or an outage).
- **`VERIFY_ROUTE` for HTML**: the adapter exists, the listing reads, the newest issue yields entries that pass the
  expectations; `FeedCheck`-style belonging is not needed (the adapter is written for that journal).
- **Coverage**: the layer counts in the coverage monitor like other route layers (sightings, misses for journals with an
  ACTIVE HTML route).

### The first five adapters

| Adapter | Pattern | Notes from the research |
|---|---|---|
| `kr-coleoptera` (Koleopterologische Rundschau) | listing → issue page, one `article` per paper | abstract and PDF per paper; one regex splits "AUTHORS: title, pp. x−y"; ActiveStorage PDF redirects |
| `taiwania` | inline-JSON issue list → issue page → per-article RIS | Airiti DOIs (not in Crossref) as the key; italics in the RIS; re-read the current issue (articles appear early) |
| `amm-biol` (Acta Musei Moraviae) | listing → issue page, `li` per paper | full abstracts, PDFs, product ids as issue keys; bilingual titles stored verbatim |
| `bishop-op` (Bishop Museum Occasional Papers) | one cumulative page, text segments | oldest first; ETag; regex over new segments only; work key = PDF path |
| `bje` (Belgian Journal of Entomology) | per-year page, sibling `h3` groups | timely where BLR is months late: the same article from BLR must merge (DOI or title within the journal) |

### Going live

- The adapters ship with **no routes**. The dev check lists the five journals with their route configs; each route is
  added on the journal's admin page (or by a small script, as `m6d-research-journals.sh`) only with Markus's go-ahead,
  after a live read of that site. Adding the route queues `VERIFY_ROUTE`, the first fetch of the site.
- Markus sets each journal's tier (CORE/BROAD) as for any journal; without it nothing is harvested.
- A journal that already has an OpenAlex id onboards through OpenAlex (the route goes ACTIVE at once), and OpenAlex's
  records win the bibliographic fields over `HTML`'s rank 5; the adapter then mainly adds abstracts, PDF links and the
  works OpenAlex lacks. That is intended.
- Identity needs no new code: a site's entry and the same article from BLR (BJE) or another layer join through the DOI or
  `WorkUpsert`'s title rule (same journal, year, `TitleKey`, first author); the plan adds a test for it, and for a site
  rebuild that changes PDF or article URLs without making duplicates.

### Testing

- Per adapter: one or two synthetic fixture pages (same structure, invented text) and the expected entries, run in the
  normal unit tests; the framework's ITs (WireMock) cover visits, conditional GET, state, modes, continuation, breakage
  and the hand-over to works and PDF candidates.
- A dev-check step per adapter: a live read of the real site (Markus's go-ahead), comparing counts and fill rates with
  the research.

## Calls made (Claude's, for Markus to check)

- **Italics in titles are dropped at storage**, as for every layer today (`TitleText.clean`; the finder gets a plain TITLE
  block). Keeping title italics for the finder is a cross-cutting change (a column or `work_text` variant, `WorkUpsert`,
  `AbstractConverter`, a finder `configHash` change and a reprocess, Crossref titles too) and a separate piece of work.
  Abstract italics are kept (JATS, as the feed layer does).
- **Order of the first adapters**: those with abstracts first (Koleopterologische Rundschau, Taiwania, Acta Musei
  Moraviae), then Bishop Museum and BJE, whose text comes from PDFs: their live value depends on the PDF route being
  switched on on the VM (`GARRULUS_GROBID_URL`), and their dev check waits for it.
- **No seeded routes** (above): every first fetch of a site is a deliberate admin act.

## Left to the builder

- Package layout (`indexer/.../layer/html/`, adapters in `…/html/sites/`), the exact `Entry`/`Expectations` records, how
  `web` validates adapter ids, the `html_issue` table shape, the cadence notice wording.
- Whether helpers live as static methods or a small object per visit.

## Open

- Which five come after the first five (research: Die Orchidee, Avonia, Palaeontos next) is decided per need, one
  adapter at a time.
