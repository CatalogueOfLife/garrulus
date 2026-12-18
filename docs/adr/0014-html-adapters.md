# ADR-0014: Per-site HTML adapters as a harvest layer

Date: 2026-12-10. Status: accepted.

## Context

M6e (design: `docs/archive/specs/2026-12-10-m6e-html-adapters-design.md`; research:
`docs/research/2026-12-09-html-adapter-sites.md`, 20 journals tested on 2026-12-09). Some journals that matter for new
names publish only on their own web pages: no Crossref, OpenAlex, feed, OAI-PMH or DOI deposit worth harvesting.
Markus expects 10 to 15 such journals over time, added in code whenever the need is seen. This ADR records what was
built and the decisions made on the way, which override the spec and the plan where they differ. Configuration is in
`docs/html-layer.md` and is not repeated here. The dev check is `docs/archive/dev-checks/m6e-dev-check.md`.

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
  (`docs/archive/dev-checks/m6e-dev-check.md`). The route config is `{"adapter":"<id>"}` and an optional `"base"`; `web` checks only the form of
  the id, so an unknown id is found by `VERIFY_ROUTE`.

### The layer and its ranks

- `Layer.HTML(5, 5)` ranks **equal last with `FEED`** (the later record wins the group): it fills gaps and every
  structured layer wins a field it has. Where a journal also has an OpenAlex id, OpenAlex wins the bibliographic fields
  and the adapter mainly adds abstracts, PDF links and the works OpenAlex lacks (BJE: months ahead of BLR). Intended.
- Its JATS abstract source is `HTML`, ranked 1 ("any other source"): these are the publishers' full abstracts, not
  teasers, so they replace a feed's abstract and are replaced only by Crossref's. No migration for it. Both rows are in
  `docs/merge-ranks.md` (`MergeRanksDocTest`). Provenance label "Journal website".
- Entries become works of layer `HTML` with identifiers DOI and `URL` (the article URL). **An entry without DOI, article URL
  and PDF URL is not stored**: the composite key (volume, first page, first author) is only the framework's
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
- **A visit is one job.** LIVE does nothing (no request) before the UTC day `revisit` after the last visit (by day, so
  a daily cron does not slip every revisit one tick). It reads the newest `reread` issues and the issues
  listed above the topmost one the route holds that it does not hold; an issue below it that it does not hold is history,
  which only BACKFILL reads (the first review of the visit logic found that a LIVE visit treating every unknown listed
  issue as new reads the whole archive on the first visit after onboarding and corrupts `last_new_issue`). ONBOARDING
  reads the newest issue and those dated within the last 120 days; BACKFILL every unread issue from
  `garrulus.first-year`, undated ones too. The page budget (`garrulus.html.pages-per-run`) counts requests for issue
  pages and what they follow, not the listing re-read by each page (else a small budget would never read an issue); the
  job continues at the next issue (the position is JSON: a last page needs the earlier pages' failure and freshness).
- **The two newest issues are read again** (`reread` 2) by KR, Taiwania, Acta Musei Moraviae and BJE: once a new issue
  is listed, the one before it is no longer the newest, and a paper the site adds to it late (Taiwania's issues overlap
  by months, KR posts papers through the year) would otherwise never be read; BACKFILL skips it as known. Bishop's one
  page is read whole anyway. Taiwania pays a RIS request per article, so `SiteContext.known(entryKey)` tells an adapter
  which entries the route stored of the issue being read: Taiwania asks RIS only of articles it does not hold (their DOI
  is the PDF's file name), and the framework keeps the stored entries an adapter skipped. Cost: an edit of a known
  Taiwania article on the site is not seen.
- **Change detection**: the listing is read conditionally only where the site has a usable validator: Bishop (a static
  file with a strong ETag) reads it with `ctx.listing`, a 304 ends the visit. The other four read it as a page, because
  their issues grow while the listing stays equal and their servers give no usable validators. Every page is cached
  for the visit, so a cumulative page that is listing and pseudo-issue at once costs one request.
- **Expectations** (`Expectations`, per adapter): minimum entries, titles on every entry, author and link fill, a parse
  rate over new candidates, an entry-key pattern, the listing count never decreasing, and a cadence for the quiet notice.
  A failed check stores nothing of that issue. Parse rate is 0.9, Taiwania's 0.95; Acta Musei Moraviae was first set to
  1.0 and one stray title-less `li` in an issue of five or more would have broken the route.
- **The newest issue of several is not held to the minimum of entries**: KR's volume, Taiwania's and Acta Musei
  Moraviae's issue fill up through the year, and a new issue that shows its first paper or two would otherwise fail the
  visit, break the route on the next one and could not be verified back until it filled up. Every other expectation
  still applies to it, and the issue before it (read again, above) is held to all of them, so a redesign is still
  noticed in the same visit. The only issue of a listing (Bishop's cumulative page) keeps the minimum. Cost: a broken
  newest issue with very few entries is caught one issue later.
- **Breakage**: the first failed visit sets the route's `last_error` and clears the listing validators (the next visit
  must not be answered 304); the second failed visit in a row makes the route BROKEN and writes the admin notice
  `HTML_ADAPTER_BROKEN`. A failed listing check keeps the old listing count, so the next visit is held to it as well.
  A **passing `VERIFY_ROUTE` resets `html_route`** (listing count, failed visits), otherwise a site that truly
  dropped issues would fail forever; the admin's ACTIVE override does not. A **BACKFILL never breaks the route**: it
  only sets `last_error`, because old issues may be laid out differently.
- **A failure inside one issue fails that issue, not the job**: a 4xx answer to an issue page or to a page the issue
  needs (Taiwania's RIS export), or a link there that is no URL, counts like an unmet expectation. The visit goes on with
  the other issues and stores them, the route gets a failed visit (BROKEN with `HTML_ADAPTER_BROKEN` on the second in a
  row), and a BACKFILL notes it in `last_error` and reads the rest of the history. Before, the job was retried in full
  (each retry re-reading the listing, the issue and every RIS) and the route went BROKEN without a notice, and a backfill
  stopped at the first dead link. Link URLs come from the kit's `Links` (spaces and brackets percent-encoded; an entry
  whose link is still unusable is unparsed). A 4xx on the listing still fails the job as any error (the site moved), and
  a 5xx, a 429 or no answer is an outage that defers it.
- HTTP-level changes follow the existing rules: a refusal of the crawling policy (robots.txt, `search=no`) makes the route
  BROKEN with the reason, an unreadable robots.txt defers as an outage. A TDM reservation (header, meta or TDMRep) is only
  recorded, as for every layer: metadata and abstracts are still harvested, only the PDF route does not ask that host.
  403/406, a challenge page or a TLS failure is a 4xx inside an issue (above), a failed listing, or an outage.
- **Quiet check** (`HTML_ADAPTER_QUIET`, one notice a month per route): no new issue within 1.5 times the adapter's cadence.
  A visit that stores at least one entry key **new to its issue counts as fresh**, like a new issue. The
  cumulative pages (Bishop's one page, BJE's year page, Acta Musei Moraviae's and Koleopterologische Rundschau's current
  issue) grow in place, so counting only new issue keys would have sent Bishop a notice every month after 18 months and BJE
  one every autumn. Cost: a site that churns its keys never looks quiet.
- **`VERIFY_ROUTE`**: `HtmlLayer.verify` is a dry visit: the adapter exists, the listing reads and is not empty, the
  newest issue yields entries that pass the expectations; when it has fewer entries than the minimum (or none) and is
  not the only issue, the issue listed after it is read and held to all of them. A 4xx inside the issue read is the
  reason. Nothing is stored. No `FeedCheck`-style belonging check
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
- The site's history is read by `ROUTE_BACKFILL`, which the onboarding pass queues only for a journal without an
  OpenAlex id, as for every route layer (`RouteLifecycle`); no special case for HTML. For a journal with an OpenAlex id
  (whose site may still hold works OpenAlex lacks) an admin queues `ROUTE_BACKFILL {"sourceId":n}` by hand after the
  onboarding.
- Test fixtures in this public repository are synthetic: the real sites' element structure with invented titles, authors
  and abstracts. A live read of each site is a dev-check step with Markus's go-ahead; the adapters' selectors are as
  tested on 2026-12-09 and nothing was fetched while building.
- Known limits (from the reviews): a base without a trailing slash loses its last path segment on a relative resolve
  (adapters resolve absolute paths); a RIS 4xx fails its issue and a RIS 5xx defers the whole job; Bishop papers without
  a "published online" date are skipped silently; `Markup`'s italics keep inner whitespace; a held key leaving the
  listing mid-visit falls back to the window rule; an entry only found by its composite key counts as parsed in the
  expectations but is not stored; a failed onboarding pass still onboards the journal and queues its route backfill,
  which then fails issue by issue; Taiwania sorts a supplement ("Suppl.") below the numbered issues of its volume, so a
  new supplement listed below the topmost held issue is history to LIVE and waits for a backfill.

## Amendment 2026-12-18: the one answered challenge

"A refusal is never worked around" has one exception: a host whose owner has agreed in writing that Garrulus answers
its bot challenge, listed in `garrulus.http.challenge-hosts` (empty by default; the VM sets `zobodat.at`, whose
Anubis the owner welcomed us to solve, an IP allow-list being impossible before 2027). Everything else is unchanged: the
User-Agent is still Garrulus's own, every request of the exchange goes through `PoliteHttp` (spacing, in-flight slot,
host checks; not the robots.txt check, the page it answers for passed it), and a challenge page of any other host is a
refusal exactly as before.

- **What is answered:** Anubis's SHA-256 proof of work (algorithms `fast` and `slow`), as written in `AnubisSolver`
  from the source of v1.29.0 (the pinned version of `AnubisIT`): the page's `anubis_challenge` JSON gives `randomData`
  and `difficulty`; the nonce counted from 0 is the first whose hex SHA-256 of `randomData + nonce` starts with that
  many zeros; `GET <base prefix>/.within.website/x/cmd/anubis/api/pass-challenge?id&response&nonce&redir&elapsedTime`
  with the verification cookie answers with a 302 and the auth cookie; the original request is then repeated once. A
  page is a challenge page when it has Anubis's `anubis_challenge` or `anubis_version` script. Any other algorithm
  (`preact`, `metarefresh`, the wasm ones), a challenge extension, an auth-request deployment, a difficulty above
  `challenge-max-difficulty` (6) or a search past `challenge-time-limit` (30 s) is not answered.
- **Cookies** (`ChallengeCookies`): only cookies whose name contains `anubis`, kept in memory per listed host (shared
  by its subdomains) until their `Max-Age`/`Expires`, sent to consented hosts only, `Secure` ones over https only; never
  written to the database or the logs. A restart solves again.
- **Not answered** means a refusal: the challenge page is returned as it is (the HTML route or the PDF route handles it
  as it handled a challenge page before: a 4xx or an HTML page instead of a PDF), the admin notice `CHALLENGE_UNSOLVED` is
  written (one a day per host, migration V36) and the host is not solved again for an hour: no retry loop. Anubis denies
  a client without `Accept-Encoding: gzip` one time in 64 at random with an error page; a page of Anubis without a
  challenge is therefore asked for once more before it counts.
- **Amendment 2026-12-18 (final review of ADR-0017):** an unanswered challenge is no longer returned as a page. Any Anubis
  page that is not answered (the host not listed, solving paused for the hour, the answer failed or unsupported) is a
  `ChallengeRefused` (non-retryable, status 403): an HTML issue fails and stores nothing, the PDF route counts a refusal.
  A 200 challenge page had been read as an issue without articles and recorded as read. One solve runs at a time per
  host, and a failure no longer drops a cookie another request has just won.
- Anubis's default policy challenges only User-Agents containing "Mozilla", which ours does not: ZOBODAT may never
  challenge us. The IT uses a policy that challenges every User-Agent. A new Anubis version is a new pin after reading its
  challenge protocol again; an unknown answer fails safe into a refusal and a notice.
