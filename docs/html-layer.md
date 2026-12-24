# HTML layer

Per-site HTML adapters (M6e, ADR-0014).

- HTML layer (M6e, `layer/html`, V22, ADR-0014): journals that publish only on their own web pages (no Crossref, OpenAlex,
  feed, OAI) are read by one small Java class each, a `SiteAdapter` bean in `layer/html/sites`; the framework (`HtmlLayer`,
  `HtmlVisit`, `HarvestHtmlHandler`) does scheduling, the crawling policy, state, breakage checks and the hand-over to
  works. `Layer.HTML(5, 5)` ranks with `FEED` (`docs/merge-ranks.md`), JATS abstract source `HTML` (rank 1, "any other
  source"); the work's provenance label is "Journal website". **No routes are seeded**: the adapters ship unused, every
  route is an admin act after a live look (the exception is `zobodat`, whose routes the weekly series job makes). Route config `{"adapter":"<id>"}` plus an optional `"base"` (the site's
  address, a public http(s) URL, overriding the adapter's default; for tests and a moved site); `web` checks only the
  form of the id (`[a-z0-9-]`, 2 to 40 characters) and `base`, the indexer fails an unknown id ("unknown adapter: x").
  The five adapters of journals' own sites (id, site, revisit, newest issues read again, cadence the quiet check expects): `kr-coleoptera`
  (Koleopterologische Rundschau, kr.coleoptera.at: `/volumes` then a volume page, one `article` per paper, heading split by
  regex, PDF, abstract when the site has it; 7 days, 2, 12 months), `taiwania` (taiwania.ntu.edu.tw: the inline JSON of
  `/allissues`, an issue page for the article ids and per article the RIS export, which carries the Airiti DOI and the
  abstract with italics, asked only for articles the route does not hold (`SiteContext.known`, the DOI is the PDF's file
  name); 1 day, 2, 4 months), `amm-biol` (Acta Musei Moraviae, ammbiol.com: the archive's tiles, a `li` per
  paper with PDF and full abstract, bilingual titles verbatim; 14 days, 2, 12 months), `bishop-op` (Bishop Museum Occasional
  Papers, hbs.bishopmuseum.org: one cumulative page that is listing and only issue, oldest first, entries are text segments
  read by regex, found again by their PDF; 7 days, 1, 12 months) and `bje` (Belgian Journal of Entomology, srbe-kbve.be:
  the year pages linked from the home page's menu, `h3` sibling pairs, PDF only; 7 days, 2, 6 months). Two newest issues
  are read again so that a paper added late to the issue before the newest is still found. An entry without
  DOI, article URL and PDF URL is not stored (`HtmlEntries.toHarvested` is null: it could not be found again); titles are
  cleaned by `TitleText.clean` (italics dropped, as for every layer), abstracts keep `<i>` through `FeedAbstracts.toJats`;
  no licence is set (closed), so the PDFs, `PdfCandidate` origin `HTML`, go to `pdf-closed` through the PDF route (the
  Bishop and BJE adapters have nothing else to read, their dev check waits for it). Identity needs no new code: DOI,
  `URL` identifier (article URL, else PDF URL) and `WorkUpsert`'s title rule within the journal.
  - Switches and properties: `GARRULUS_LAYERS_HTML_ENABLED` (`garrulus.layers.html.enabled`, true; false also turns the
    handler off), `GARRULUS_LAYERS_HTML_CRON` (`garrulus.layers.html-cron`, `0 0 7 * * *` UTC, behind the harvest
    switch: one LIVE `HARVEST_HTML` job per ACTIVE route of a harvestable journal, `HARVEST_HTML=2` in the type limits; the
    job's `from` matters only while the route holds none of the listed issues, below), `GARRULUS_HTML_PAGES_PER_RUN` (`garrulus.html.pages-per-run`, 50 requests for
    issue pages and their follow-ups per job page; the listing, read again by each page, is not counted; a job goes on
    with a continuation at the next issue, its position JSON `{"next","failed","fresh","held"}`).
  - The visit (one job, `HtmlLayer.page`): a LIVE job does nothing before the UTC day `revisit` after the last visit (no
    request; `html_route.last_visit`; it is due on that day, not that instant, so a daily cron does not slip a tick). It
    reads the listing (conditional with `source_route.http_etag`/`http_last_modified` only through `ctx.listing`, which
    only Bishop uses: a 304 ends the visit, route ok, failure count unchanged; the other four read their listing with
    `ctx.page`, because their issues grow while the listing stays the same; every page is cached for the visit, so reading
    a page twice costs one request), then: `LIVE` reads the newest `reread` issues and the issues listed above the topmost one
    the route holds that it does not hold (an issue below it that it does not hold is history, the backfill's; holding
    none, the onboarding window); `ONBOARDING` the issues dated on or after the job's `from` (120 days; a partial date
    reaches to its last day) and always the newest; `BACKFILL` every issue not read before from `garrulus.first-year`
    on (undated ones too). The rollout, `ROUTE_BACKFILL` and `RouteLifecycle` treat the route like every other layer's:
    the onboarding pass queues `ROUTE_BACKFILL` only for a journal without an OpenAlex id, so for a journal with one an
    admin queues `ROUTE_BACKFILL {"sourceId":n}` once the route is ACTIVE (else the site's history is never read).
  - State (V22): `html_route` (listing count, last visit, last new issue, failed visits) and `html_issue` (issue key,
    label, url, first seen, last read, entry key to content hash, candidate keys the adapter could not parse), both
    cascading from `source_route`. Only entries whose key is new or whose hash changed become works (an unchanged entry
    writes nothing; the same key twice in an issue is one entry); the issue row is written after the works.
  - Expectations (`Expectations`, `ExpectationCheck`), held to every issue read: minimum entries (not asked of the newest
    issue of a listing of several, which may still be filling up, e.g. a new KR volume with its first paper; the issue
    before it, read again, is held to it; the only issue of a listing, Bishop's, keeps it; stored entries an adapter
    skipped as known count toward it), no entry without a
    title, author and link fill (0 = the site has none, not checked), parse rate over the new candidates (from 5 of them;
    with fewer, one new parsed entry is enough; an entry with no key counts as unparsed), an entry-key pattern (Taiwania's
    DOI), and across visits the listing count never decreasing (`ExpectationCheck.listing`; a failed listing check keeps
    the old count). Parse rate 0.9 for all but Taiwania (0.95); AMM tolerates one stray title-less `li` that way. An
    issue that fails stores **nothing** (no work, no `html_issue`) and makes the visit failed; the other issues go on.
  - Breakage: a failed LIVE or ONBOARDING visit puts its first reason into the route's `last_error` and clears the
    listing validators (the next visit reads again); the second failed visit in a row makes the route BROKEN and writes
    the admin notice `HTML_ADAPTER_BROKEN` (key `html-broken:<route>:<day>`); a visit without failure resets the count
    and stores the validators. A BACKFILL job only sets `last_error` (old issues may be laid out differently): it
    never counts toward BROKEN nor touches `html_route` or the validators. A crawling-policy refusal (robots.txt,
    `search=no`) makes the route BROKEN as for any layer, `ROBOTS_UNAVAILABLE` defers, a 5xx, 429 or no answer is an
    outage that defers the job; a 4xx on the listing fails the job like any error (attempts, then BROKEN), except a 401, 403,
    404 or 410 on a route that harvested before, which is waited out for 3 days (`docs/harvest.md`). A 4xx inside
    one issue (its page, a page it needs such as Taiwania's RIS) or a link there that is no URL fails only that issue,
    like an unmet expectation (`HtmlLayer.issueFailure`): the visit goes on with the other issues and counts as failed,
    and a BACKFILL notes it in `last_error` and reads the rest. A TDM reservation is only recorded (only the PDF route
    stops). `HTML_ADAPTER_QUIET` (key `html-quiet:<route>:<yyyy-mm>`,
    at most one a month): no new issue for 1.5 times the adapter's cadence. The visit counts as fresh (sets
    `last_new_issue`) when a new issue appeared **or** an issue stored an entry key new to it (the cumulative pages of
    Bishop, BJE, AMM and KR's current volume grow in place), so only a site that publishes nothing looks quiet. The
    notices are mailed like the other admin notices.
  - `VERIFY_ROUTE` of an HTML route (`HtmlLayer.verify`, a dry visit: nothing stored, no validators): the adapter exists,
    the listing is not empty and the newest issue yields at least one entry that passes the expectations (when it has
    fewer than the minimum and is not the only issue, the issue after it is read and held to all of them; a 4xx inside
    the issue is the reason); refusals as for a feed. A passing verification **resets `html_route`** (listing count null, failed visits 0; last visit and last
    new issue stay): a site whose listing legitimately shrank must be revivable. The admin ACTIVE override does not reset it.
  - Sampling (`HtmlLayer.sample`, used by `SampleFetcher`, `docs/journal-registry.md` "Sampling and score"): a dry read of a
    VERIFIED or ACTIVE route for candidate sampling: the listing, then the newest issues (at most 5, issues dated before
    `garrulus.first-year` skipped) until `want` entries dated first-year or later are found, newest first by date (an entry
    without a date has its issue's). Nothing is stored and the adapter's expectations are not checked; a 4xx inside an issue
    skips that issue; an adapter whose switch is off (`AdapterSwitchedOff`) gives no sample and no request. The adapter's
    PDF links are read for their text by `GrobidSamplePdfText` (`docs/pdf-route.md`).
  - Coverage monitor and layer health count the layer like the other route layers (no zero-yield FAILING without a DONE run).
  - Adding an adapter: a `@Component` implementing `SiteAdapter` in `layer/html/sites` (id, `defaultBase`, `revisit`,
    `reread`, `expect`, `issues`, `entries`) built on the kit (`layer/html/kit`: `Groups`, `Fields`, `Dates`, `Markup`,
    `Pages`, `Ris`, `InlineJson`, `PartialDate`, `Links`: every link URL comes from `Links`, never a raw `absUrl` or
    `URI.create`, which refuse a space or a bracket; an adapter never builds an HTTP client, it reads through the
    `SiteContext`, whose `known(entryKey)` says what the route stored of the issue being read), synthetic fixtures under `indexer/src/test/resources` (the real site's element structure, invented
    titles, authors and abstracts; never a real page, all these sites are rights reserved), a unit test with `FakeSiteContext`
    and a test of its expectations; no route, no seed. Never fetched and no adapter: Australasian Journal of Herpetology,
    Folia Conchyliologica, Zoological Systematics (they refuse automated clients), Entomotaxonomia (TDM), Studies and
    Reports (TLS chain), whole-issue-PDF sites, Google Sites (`docs/research/2026-12-09-html-adapter-sites.md`). ZOBODAT has its own
    adapter, below.
  - The `zobodat` adapter (`ZobodatAdapter`, `docs/archive/specs/2026-12-18-zobodat-route-design.md`, section 5; pages parsed by
    `indexer/.../zobodat/ZobodatPages`): one route per ZOBODAT series, config `{"adapter":"zobodat","series":N}` (`series`, a
    number, is required), made PENDING by the weekly `ZOBODAT_SERIES` job (`docs/journal-registry.md`); `base` defaults to
    `garrulus.zobodat.base-url` (`https://www.zobodat.at/`). Issues are the volumes of the series page
    (`publikation_series.php?id=N`, newest first, key the volume id, label the volume's label such as `24_5`, date its year,
    a range its last year); the next page of volumes (`volumes_p=2`, 100 to a page) is read only while the last volume of the
    page is not before `garrulus.first-year` (no ZOBODAT-specific first year), and volumes before it are not issues. Entries
    come from the volume page (`publikation_volumes.php?id=V`, a paginated one is followed to its end, each page once, at
    most 50), which holds every article, so an article page is never fetched: key and identifier the article id
    (`IdScheme.ZOBODAT`, the work's strong id), article URL `publikation_articles.php?id=N`, PDF candidate, authors, pages, the
    series page's volume label as volume and, for a `<vol>_<no>` label, the number after the underscore as issue (`38_2`
    is issue 2: the volume and page rule of `WorkUpsert` then keeps two issues of a volume apart), the citation's year (the volume's when it has none); no DOI, no abstract. The title
    is cut from the right by the series title and the label (ZOBODAT joins German and English titles and uses " – " itself).
    An article before the first year is skipped; an entry the page shows but `ZobodatPages` cannot read is `unparsed` as
    `article:<id>`. Expectations: no minimum of entries (a volume without articles exists; `VERIFY_ROUTE` still wants entries
    from the newest volume that has some), no author or link fill, parse rate 0.9, key pattern `\d{1,9}`, **no cadence, so
    never an `HTML_ADAPTER_QUIET`**; 2 volumes read again, `revisit` zero (always due).
  - The ZOBODAT route's lifecycle: **the HTML cron skips these routes** (`LayerScheduler`, `ZobodatAdapter.isRoute`): the weekly
    series job queues a harvest for a followed journal's ACTIVE route when its series gained a volume from the first year on:
    a LIVE `HARVEST_HTML` when the new volume is among the newest 2 of the listing (what a LIVE visit reads), and the route's
    BACKFILL (`HARVEST_HTML` mode BACKFILL, BACKGROUND, dedup key `route-backfill:<route id>:<date>`, not while one is queued
    or running) when it is further down: ZOBODAT digitises older volumes late, and only a BACKFILL reads a volume below the
    newest that the route does not hold. Nothing counts as gained while the series' stored volume list is empty, and a series
    page with neither a title nor volumes (or an Anubis page) is a failed read, never data. When a series' ISSNs find
    another journal than its own (and not its own among them), the series moves there with its route (as an admin's MOVE)
    and the old journal leaves the collection unless another series still maps to it. A new route of a FOLLOWED or CANDIDATE
    journal gets `VERIFY_ROUTE` (BACKGROUND) from the series job at once: a followed journal's route is then harvested, a
    candidate's is VERIFIED so that sampling can read it (the rollout takes the routes of FOLLOWED journals only, so a
    verified candidate route is not harvested before the journal's promotion). A passing verification leaves a ZOBODAT
    route VERIFIED even for a journal OpenAlex has and has not onboarded (other layers' routes go ACTIVE at once there), so the
    rollout's onboarding pass runs; **the end of that pass queues the backfill of that route alone** (`RouteBackfill.enqueueRoute`: a
    `HARVEST_HTML` in mode BACKFILL, dedup key `route-backfill:<route id>`, from `garrulus.first-year`, BACKFILL priority, also for a journal with an OpenAlex id, where other routes' passes queue
    nothing; not for a ceased journal, no Crossref history, no probe). The switch `garrulus.zobodat.enabled` off makes
    `issues`/`entries` throw `AdapterSwitchedOff` (an `IllegalStateException`) before any request: `HtmlLayer` turns it into a
    `ServiceOutageException` (the task is deferred 6 hours without using an attempt, the run is DEFERRED, the route, `html_route`
    and the backfill state stay as they are, nothing counts toward BROKEN) and `VERIFY_ROUTE` leaves the route as it is and
    defers the same way; below the adapter, `PoliteHttp` refuses zobodat.at while the switch is off (`HostRefused`, nothing
    sent). Requests only through `PoliteHttp` (limiter key `zobodat.at`, the one in-flight slot, the Anubis answer for
    consented hosts; an unanswered Anubis page is a `ChallengeRefused`, and `ZobodatAdapter` also takes any page that is an
    Anubis page as an I/O failure, so a volume read during a refusal is never stored as empty). Tests read hand-made fixtures (`src/test/resources/zobodat`); no request ever goes to zobodat.at.
