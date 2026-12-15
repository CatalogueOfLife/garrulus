# M6e: per-site HTML adapters — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A harvest layer `HTML` whose routes name a per-journal Java adapter, a shared toolkit and framework that make
an adapter short, and the first five adapters (Koleopterologische Rundschau, Acta Musei Moraviae, Taiwania, Bishop
Museum Occasional Papers, Belgian Journal of Entomology).

**Architecture:** `HtmlLayer` implements `HarvestLayer` like the other route layers and runs a *visit*: the adapter
lists issues and reads entries through a policy-checked `SiteContext`; the framework decides which issues to read
(new ones, the newest `reread()`, the job's mode and window), diffs entries by key and content hash against
`html_issue`, checks the adapter's `Expectations`, turns entries into `HarvestedWork` with `URL`/DOI identifiers and
`PdfCandidate`s (origin `HTML`, so the PDF route fetches their text), and counts failed visits in `html_route` (twice in a
row: BROKEN plus an admin notice). Adapters are Spring beans found by id.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), WireMock + Testcontainers ITs, React/Mantine +
vitest/msw. New dependency `org.jsoup:jsoup:1.23.2` (MIT; already in `~/.m2`, the offline build resolves it).

**Spec:** `docs/archive/specs/2026-12-10-m6e-html-adapters-design.md` (approved 2026-12-10). Site facts (selectors,
regexes, URL patterns, fill rates): `docs/research/2026-12-09-html-adapter-sites.md`, sections 1, 3, 7, 13 and 14; read
your adapter's section before coding.

## Global Constraints

- Migration `V22__html_layer.sql`; never edit V1–V21. `web` validates the schema: deploy it with the same migration.
- `Layer.HTML(5, 5)`; its JATS abstract source is `"HTML"` (rank 1 in `WorkMerger.jatsRank` without a code change: "any
  other source"). `docs/merge-ranks.md` gets the layer row and the JATS note in the same commit (`MergeRanksDocTest`).
- Every request through `PoliteHttp` under the crawling policy (robots.txt, delays, `search=no`, TDM). User-Agent
  unchanged, never a browser UA, a refusal is never worked around. An adapter never builds an HTTP client.
- Never fetched, and no adapter for: Australasian Journal of Herpetology, Folia Conchyliologica, Zoological Systematics,
  Entomotaxonomia (HEP), Studies and Reports, ZOBODAT, any whole-issue-PDF site, Google Sites.
- Titles are stored cleaned by `TitleText.clean` like every layer's (italics dropped); abstracts keep `<i>` through
  `FeedAbstracts.toJats(html, title)`. No licence is set (all five are all rights reserved: closed).
- Test fixtures in this public repository are **synthetic**: the real sites' element structure with invented titles,
  authors and abstracts (Latin names may be real). No real page is committed.
- Adapters ship with **no routes**; nothing seeds them (no `routes-seed.tsv` rows). Live reads happen only in the dev
  check, with Markus's go-ahead.
- Properties: `garrulus.layers.html.enabled` (`GARRULUS_LAYERS_HTML_ENABLED`, true), `garrulus.layers.html-cron`
  (`GARRULUS_LAYERS_HTML_CRON`, `0 0 7 * * *` UTC, behind the harvest switch), `garrulus.html.pages-per-run`
  (`GARRULUS_HTML_PAGES_PER_RUN`, 50), type limit `HARVEST_HTML=2` added to the default
  `GARRULUS_INDEXER_TYPE_LIMITS`.
- Commits: conventional style as in `git log`, never mentioning Claude, no trailers. Build with `$TMPDIR/m.sh` (offline
  Maven wrapper) and always `-am`.

## Review Focus

1. **A site redesign**: the listing answers 200 but the entry selector finds nothing. Nothing of that issue is stored,
   the route's `last_error` names the check, the second such visit in a row makes it BROKEN with one
   `HTML_ADAPTER_BROKEN` notice; a good visit in between resets the count. Test in Task 4
   (`redesignBreaksRouteOnSecondVisit`).
2. **A listing that answers 304**: the visit ends at once, no issue is read, the failure count is unchanged and the route
   is marked ok. Test in Task 4 (`notModifiedListingReadsNothing`).
3. **The same article twice**: two entries with one key in an issue (a reprint, a list repeated in a sidebar) store one
   work; an entry already stored and unchanged is not written again on the next visit, a changed one (an abstract added
   later, as Koleopterologische Rundschau does) is. Test in Task 4 (`duplicateKeysStoredOnceAndChangedEntryRewritten`).
4. **A page that lies about its encoding** (`<meta charset="utf-16">` on UTF-8 bytes, a BOM, no charset in the header):
   text is read as UTF-8 without U+FFFD or "Ã". Test in Task 2 (`lyingMetaCharsetReadAsUtf8`).
5. **An entry with less than a work needs**: no title → not stored, counted as unparsed; a year-only date → `year` set,
   `publication_date` null; no authors, no PDF → stored (`TITLE_ONLY`). Test in Task 3 (`thinEntriesBecomeWorksOrNothing`).

---

### Task 1: The HTML layer in the store (V22)

**Files:**
- Modify: `store/src/main/java/org/catalogueoflife/garrulus/store/work/Layer.java` (+ `HTML(5, 5)` after `FEED`, javadoc:
  per-journal site adapters, fills gaps like FEED; its JATS abstract (`HTML`) ranks as any other source)
- Create: `store/src/main/resources/db/migration/V22__html_layer.sql`
- Create: `store/.../html/HtmlIssue.java`, `HtmlRoute.java`, `HtmlStateMapper.java` + `HtmlStateMapper.xml`
- Modify: `docs/merge-ranks.md` (layer row `HTML | 5 | 5 | Per-journal site adapters (M6e): fills gaps like FEED.`;
  under the JATS table: `HTML` falls under "any other source")
- Test: `store/src/test/.../html/HtmlStateMapperIT.java`; `MergeRanksDocTest` (existing) stays green

V22:
```sql
CREATE TABLE html_route (
  route_id bigint PRIMARY KEY REFERENCES source_route ON DELETE CASCADE,
  listing_count integer, last_visit timestamptz, last_new_issue timestamptz,
  failed_visits integer NOT NULL DEFAULT 0);
CREATE TABLE html_issue (
  route_id bigint NOT NULL REFERENCES source_route ON DELETE CASCADE,
  issue_key text NOT NULL, label text, url text NOT NULL,
  first_seen timestamptz NOT NULL DEFAULT now(), last_read timestamptz,
  entries jsonb NOT NULL DEFAULT '{}',          -- entry key -> content hash
  unparsed text[] NOT NULL DEFAULT '{}',        -- candidate keys the adapter could not parse
  PRIMARY KEY (route_id, issue_key));
```
plus the `admin_notice_kind_check` recreated with `'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET'` added to the V20 list.

**Interfaces:**
- Produces: `Layer.HTML`; `record HtmlRoute(long routeId, @Nullable Integer listingCount, @Nullable Instant lastVisit,
  @Nullable Instant lastNewIssue, int failedVisits)`; `record HtmlIssue(long routeId, String issueKey, @Nullable String
  label, String url, Instant firstSeen, @Nullable Instant lastRead, Map<String, String> entries, List<String> unparsed)`;
  `HtmlStateMapper`: `@Nullable HtmlRoute route(long routeId)`, `int upsertRoute(HtmlRoute r)`,
  `List<HtmlIssue> issues(long routeId)`, `@Nullable HtmlIssue issue(long routeId, String issueKey)`,
  `int upsertIssue(HtmlIssue i)` (first_seen kept on update).

- [ ] **Step 1: Failing tests** — `routeStateRoundTrip`, `issueEntriesAndUnparsedRoundTrip` (a map of 3 keys and 2
  unparsed survive; an update keeps `first_seen`), `deletedRouteDropsItsState` (cascade), `htmlNoticeKindsAccepted`
  (`AdminNoticeMapper.insert("HTML_ADAPTER_BROKEN", …)` succeeds).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl store -am verify -Dit.test=HtmlStateMapperIT -Dtest=MergeRanksDocTest` → FAIL.
- [ ] **Step 3:** implement (jsonb through the existing `JsonbStringTypeHandler` or a map handler; `text[]` as the store
  already maps arrays). Grep for hand-written layer lists (`Layer.values()` users are fine).
- [ ] **Step 4:** same command → PASS; `$TMPDIR/m.sh -pl web -am verify -Dit.test=SchemaCheckIT` → PASS.
- [ ] **Step 5:** commit `feat(store): the HTML layer and its route and issue state (V22)`.

### Task 2: The toolkit

**Files:**
- Modify: `indexer/pom.xml` (`org.jsoup:jsoup:1.23.2`)
- Create in `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/layer/html/kit/`: `Pages.java`, `Markup.java`,
  `Groups.java`, `Fields.java`, `PartialDate.java`, `Dates.java`, `Ris.java`, `InlineJson.java`
- Test: `indexer/src/test/.../layer/html/kit/{Pages,Markup,Groups,Fields,Dates,Ris,InlineJson}Test.java`

**Interfaces (produces):**
- `Pages.parse(byte[] body, @Nullable String contentType, URI base, @Nullable Charset forced) -> org.jsoup.nodes.Document`:
  forced charset wins; else the header's charset; else UTF-8 when the bytes are valid UTF-8 (whatever a meta says), else
  windows-1252; a BOM is stripped; `base` set so `absUrl` works.
- `Markup.italics(Element e) -> String`: the element's content as HTML keeping only `<i>`/`<em>` (written `<i>`),
  entities decoded, whitespace collapsed, trimmed; `Markup.text(Element e) -> String` plain, collapsed.
- `Groups.siblings(Element container, Predicate<Element> start) -> List<List<Element>>`: each group from a start element
  up to the next one, empty elements (no text, no link) skipped. `Groups.segments(Element block) -> List<Element>`: the
  block's child nodes split at `<br>`, each part wrapped in a new `<span>` (so selectors and `Markup` work on it).
- `Fields.authors(String s) -> List<String>`: split at `&`, `;`, ` and `, ` und `, ` y `, ` et ` and at commas, except a
  comma followed only by initials (`Evenhuis, N.L. & Pape, T.` → `[Evenhuis, N.L., Pape, T.]`); caps kept verbatim.
  `Fields.pages(String s) -> @Nullable String` (`pp. 1−19` with U+2212 or en dash → `1-19`; `p. 7` → `7`).
- `record PartialDate(int year, @Nullable Integer month, @Nullable Integer day)` with `@Nullable LocalDate full()`.
  `Dates.parse(String text) -> @Nullable PartialDate`: the first date in the text, in these forms: ISO `2025-08-06`,
  `2025/07/25`, `31 December, 2025`, `06 August 2025`, `2025  August 06` (any spaces), `December 2025`, a lone year
  `2025`; month names English, German, Spanish, French (full and 3-letter).
- `Ris.parse(String text) -> List<Map<String, List<String>>>` (tags `XX  - value`, records end at `ER`).
- `InlineJson.find(String html, Pattern p) -> @Nullable JsonNode` (group 1 parsed with `FinderJson.mapper()`; null when
  absent or unparseable).

- [ ] **Step 1: Failing tests** — `lyingMetaCharsetReadAsUtf8` (Review Focus 4: bytes `Médecine` with
  `<meta charset="utf-16">`, no header charset, and a BOM variant → text `Médecine`, no `�`, no `Ã`),
  `headerLatin1Honoured`, `italicsOnlyKept` (`<b>A</b> <em>Carabus</em> <span>x</span>&amp;` → `A <i>Carabus</i> x&`),
  `siblingGroupsSkipEmpty` (h3 BJE / empty p / h3 title / h3 BJE / h3 title → 2 groups of 2),
  `segmentsSplitAtBr` (3 segments, the second's `a[href]` found), `authorsSplit` (`M. BALKENOHL` → 1;
  `BULIRSCH P. & MAGRINI P.` → 2; `Evenhuis, N.L. & Pape, T.` → 2; `Jérôme Constant, Ana Pérez y Luis Gil` → 3),
  `pagesNormalised`, `datesInAllForms` (each form above, `Published on 31 December, 2025` → 2025-12-31,
  `2025  August 06` → 2025-08-06, `Mai 2024` → 2024-05 no day, `2026` → year only), `risRecords` (two records, `AU`
  repeated, `AB` with `<i>`), `inlineJsonFound` (`issues={"2026":[{"vol":71,"issue":"1"}]};` → node; broken JSON →
  null).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am test -Dtest='*.html.kit.*Test'` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): a toolkit for reading journal web pages`.

### Task 3: The adapter contract and entries to works

**Files:**
- Create in `indexer/.../layer/html/`: `SiteAdapter.java`, `IssueRef.java`, `Entry.java`, `IssueEntries.java`,
  `Expectations.java`, `SiteContext.java` (interface), `ListingUnchanged.java`, `SiteAdapters.java`, `HtmlEntries.java`,
  `ExpectationCheck.java`
- Test: `indexer/src/test/.../layer/html/HtmlEntriesTest.java`, `ExpectationCheckTest.java`

**Interfaces (produces):**
```java
public interface SiteAdapter {
  String id();                       // the route config's "adapter"
  URI defaultBase();                 // the site; a route config "base" overrides it (ITs, a moved site)
  Duration revisit();                // a LIVE job does nothing until this long after the last visit
  int reread();                      // the newest issues read again on every visit (they grow)
  Expectations expect();
  List<IssueRef> issues(SiteContext ctx) throws IOException;            // newest first
  IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException;
}
public record IssueRef(String key, URI url, @Nullable String label, @Nullable PartialDate date) {}
public record Entry(String title, List<String> authors, @Nullable String volume, @Nullable String issue,
    @Nullable String pages, @Nullable PartialDate date, @Nullable String abstractHtml, @Nullable String doi,
    @Nullable URI articleUrl, @Nullable URI pdfUrl, @Nullable String language) {
  public @Nullable String key();     // normalised DOI > WebUrls(articleUrl) > WebUrls(pdfUrl) > "v<volume>p<first page>a<first author>"; null without any
  public String hash();              // sha-256 hex of all fields
}
public record IssueEntries(List<Entry> entries, List<String> unparsed) {}   // unparsed: candidate keys that failed
public record Expectations(int minEntries, double authorsFill, double linkFill, double parseRate,
    @Nullable Pattern keyPattern, Period cadence) {}
public interface SiteContext {
  JsonNode config(); URI base(); int firstYear();
  Document listing(URI url) throws IOException;          // conditional GET with the route's validators; throws ListingUnchanged on 304
  Document page(URI url) throws IOException;             // cached per visit (a pseudo-issue reuses the listing)
  Document page(URI url, Charset forced) throws IOException;
  String text(URI url) throws IOException;               // RIS and other plain answers
}
```
- `SiteAdapters` (Spring `@Component`, all `SiteAdapter` beans): `@Nullable SiteAdapter get(String id)`,
  `Set<String> ids()`; two beans with one id fail the start.
- `HtmlEntries.toHarvested(Entry e, long sourceId) -> @Nullable HarvestedWork`: null without a title or key;
  `Layer.HTML`; identifiers DOI (`IdScheme`) and `URL` (`WebUrls.normalise(articleUrl)`, else of `pdfUrl` when there is
  neither DOI nor article URL); `year` from the date, `publicationDate` only for a full date; volume, issue, pages,
  authors; `abstractJats = FeedAbstracts.toJats(abstractHtml, title)`, `abstractJatsSource = "HTML"`; licence null;
  `declaredLanguage = language`; a `PdfCandidate(pdfUrl, "HTML", null, false)`. Build the `Work` as
  `FeedItems.toHarvested` does.
- `ExpectationCheck.check(Expectations x, IssueEntries read, Set<String> knownKeys, Set<String> knownUnparsed) ->
  @Nullable String` (null = passes, else the reason, e.g. `"authors on 12% of 25 entries (expected 90%)"`): entries ≥
  `minEntries`; title on 100 %; authors ≥ `authorsFill` and article-or-PDF link ≥ `linkFill` over all entries (a fill of
  0 means the adapter has no such field: not checked); the parse rate over *new* candidates (keys not known, unparsed not
  known) ≥ `parseRate` when there are 5 or more, and with fewer at least one new parsed entry when any new candidate
  failed; every key matches `keyPattern` when set. `ExpectationCheck.listing(int count, @Nullable Integer before) ->
  @Nullable String`: zero issues, or fewer than before.

- [ ] **Step 1: Failing tests** — `thinEntriesBecomeWorksOrNothing` (Review Focus 5), `keyPrefersDoiThenUrls`,
  `pdfUrlIsTheUrlIdentifierOnlyWithoutDoiAndArticle`, `abstractBecomesHtmlJats` (source `"HTML"`, `<i>` kept, a
  60-letter teaser → null), `pdfCandidateOriginHtml`; `ExpectationCheckTest`: `tooFewEntries`, `missingTitleFails`,
  `authorsFillBelowThreshold`, `zeroFillNotChecked`, `parseRateCountsOnlyNewCandidates` (20 known unparsed + 6 new
  parsed passes), `fewNewCandidatesAllFailing` (2 new unparsed, 0 new parsed → fails), `keyPatternMismatch`,
  `listingShrinks`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am test -Dtest='HtmlEntriesTest,ExpectationCheckTest'` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): the site adapter contract and entries as works`.

### Task 4: The visit, the handler and the schedule

**Files:**
- Create: `indexer/.../layer/html/HtmlLayer.java` (`HarvestLayer`), `HtmlVisit.java` (the per-job `SiteContext`
  implementation and its fetch count), `HarvestHtmlHandler.java` (extends `LayerHarvestHandler`, `lastPage` →
  `RouteLifecycle.lastPage`)
- Modify: `indexer/.../layer/LayerScheduler.java` (`html()`, `@Scheduled(cron = "${garrulus.layers.html-cron:0 0 7 * *
  *}", zone = "UTC")`, `@SchedulerLock(name = "layer-html", lockAtLeastFor = "PT1M")`, `if (on(Layer.HTML))
  routeJobs(Layer.HTML, false)`), `indexer/src/main/resources/application.yml` (the properties and type limit of Global
  Constraints)
- Test: `indexer/src/test/.../layer/html/HtmlLayerIT.java` (WireMock + Testcontainers, pattern of `FeedLayerIT`, a
  test-only `SiteAdapter` bean reading a synthetic two-level site), `LayerSchedulerTest.java` (existing)

Behaviour of one page (`HtmlLayer.page(job, position)`):
1. Route config `adapter` unknown → `IllegalStateException("unknown adapter: <id>")` (fails, attempts, BROKEN at the
   last). LIVE and not due (`html_route.last_visit` + `revisit()` in the future) → an empty last page, nothing fetched.
2. `issues(ctx)`; `ListingUnchanged` → an empty last page (Review Focus 2); `ExpectationCheck.listing` failure → a
   failed visit (step 5).
3. Issues to read: LIVE: keys not in `html_issue` plus the newest `reread()`; ONBOARDING: those with a date ≥
   `job.from()` and always the newest; BACKFILL: every issue not yet in `html_issue` whose year ≥ `firstYear` (undated:
   all). A continuation `position` is the key of the next issue to read; the listing is read again (unconditionally).
4. Per issue: `entries(ctx, issue)`; check; on failure nothing of that issue is stored and the visit counts as failed,
   the other issues go on; on success entries are deduplicated by key, those whose key is new or whose hash changed go
   into the page's works (`HtmlEntries.toHarvested`), and `html_issue` is written (entries map, unparsed, `last_read`)
   in `LayerPage.afterStore`. Before each issue: when the visit's fetches reached `garrulus.html.pages-per-run`, the
   page ends with `nextPosition` = that issue's key.
5. At the end (last page only): `html_route` gets `last_visit`, `listing_count`, `last_new_issue` (when a new issue
   key came); `failed_visits` +1 on a failed visit, else 0. A failed visit sets the route's `last_error` to the reason;
   at `failed_visits` = 2 the route is BROKEN with that reason and an `admin_notice` `HTML_ADAPTER_BROKEN` (key
   `html-broken:<routeId>:<yyyy-mm-dd>`, subject `Garrulus: HTML adapter <id> of "<journal>" is broken`, body naming
   the route, the reason and "check the site, adjust the adapter, then verify the route again"). When `last_new_issue`
   (else `first_seen` of the newest issue) is older than 1.5 × `cadence`: one `HTML_ADAPTER_QUIET` notice per route
   and month (key `html-quiet:<routeId>:<yyyy-mm>`).
6. HTTP: every fetch through `PoliteHttp.get` (crawl policy applies; refusals reach `LayerHarvestHandler`, which marks
   the route BROKEN as for feeds); the listing's validators in `source_route.http_etag/http_last_modified`
   (`SourceRouteMapper.httpState/setHttpState`), written only after a visit without failure.
7. Coverage and layer health work per `Layer` value and route; check `CoverageCheckHandler` and its mappers for a
   hand-written list of route layers and add `HTML` if there is one (none was found while planning).

- [ ] **Step 1: Failing tests** — `firstVisitStoresEntriesWithPdfCandidates` (works with `HTML` sightings, `URL` ids,
  `work_pdf_link` origin `HTML`), `secondVisitWritesNothingUnchanged`,
  `duplicateKeysStoredOnceAndChangedEntryRewritten` (Review Focus 3), `notModifiedListingReadsNothing` (Review Focus 2),
  `redesignBreaksRouteOnSecondVisit` (Review Focus 1: one notice, route BROKEN, a good visit between two failures resets),
  `liveVisitNotDueFetchesNothing`, `pageBudgetContinuesAtNextIssue` (budget 3, 5 issues → 2 pages, every issue read
  once), `backfillReadsOldIssuesFromFirstYear`, `onboardingReadsWindowAndNewest`, `quietSiteWritesOneNoticeAMonth`,
  `robotsDisallowMarksRouteBroken`, `unknownAdapterFails`, `schedulerEnqueuesHtmlJobsForActiveRoutes`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=HtmlLayerIT -Dtest=LayerSchedulerTest` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): the HTML layer: visits, state and breakage checks`.

### Task 5: Route verification, admin forms and provenance

**Files:**
- Modify: `indexer/.../route/VerifyRouteHandler.java` (`case "HTML" -> html(cfg)`; the default `passed()` rule, as
  ZENODO), `web/.../api/RouteConfigCheck.java` (`LAYERS` + `HTML`; config: `adapter` required, matching
  `^[a-z0-9][a-z0-9-]{1,39}$`; an optional `base` passes `urlProblem`), `web/.../api/public_/ProvenanceBuilder.java`
  (label `"HTML"` → `"Journal website"`, record link scheme `URL`), `web/src/main/resources/static/api/openapi.yaml`
  (`HTML` in the layer enum and list text), `frontend/src/pages/admin/adminUi.tsx` (`ROUTE_LAYERS` + `'HTML'`,
  `CONFIG_EXAMPLE.HTML = '{"adapter":"…"}'`)
- Test: `indexer/src/test/.../route/VerifyRouteHandlerIT.java`, `web/src/test/.../api/RouteConfigCheckTest.java`,
  `web/src/test/.../api/public_/ProvenanceBuilderTest.java`, `frontend/src/pages/admin/AdminJournalPage.test.tsx`

`html(cfg)`: the adapter exists (`"unknown adapter: <id>"`), `issues()` returns at least one, and the newest issue's
`entries()` pass `ExpectationCheck` with no known keys; nothing is written to `html_route`/`html_issue` and no work is
stored (the same `HtmlVisit`, dry). `web` cannot know the adapter ids (they live in the indexer): it checks the form only.

- [ ] **Step 1: Failing tests** — `htmlRoutePassesWithEntries`, `unknownAdapterFailsVerification`,
  `emptyIssueFailsVerification`, `verificationStoresNothing`; `htmlConfigNeedsAdapter`, `htmlBaseMustBePublic`;
  `htmlLayerLabelledJournalWebsite`; frontend `offersHtmlLayer`.
- [ ] **Step 2:** run them (`-Dit.test=VerifyRouteHandlerIT`, `-Dtest='RouteConfigCheckTest,ProvenanceBuilderTest'`,
  `cd frontend && npm test -- AdminJournalPage`) → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS; `$TMPDIR/m.sh -pl web -am verify -Dtest=OpenApiCoverageTest` → PASS.
- [ ] **Step 5:** commit `feat: HTML routes, their verification and admin forms`.

### Task 6: Adapters with abstracts: Koleopterologische Rundschau and Acta Musei Moraviae

**Files:**
- Create: `indexer/.../layer/html/sites/KrColeopteraAdapter.java` (id `kr-coleoptera`, base `https://kr.coleoptera.at`),
  `AmmBiolAdapter.java` (id `amm-biol`, base `https://www.ammbiol.com`)
- Create fixtures `indexer/src/test/resources/html/kr-coleoptera/{volumes.html,volume-38.html}`,
  `html/amm-biol/{archive.html,issue-375.html}` (synthetic, research structure)
- Test: `indexer/src/test/.../layer/html/sites/KrColeopteraAdapterTest.java`, `AmmBiolAdapterTest.java` (a fake
  `SiteContext` serving the fixtures)

Site rules (research sections 13 and 1; selectors there are tested):
- `kr-coleoptera`: listing `/volumes`, issues `a[href*="/volumes/"]` keyed by the numeric id, newest = highest; volume
  page entries `ul > li > article`; heading `div.font-bold` split by the research's regex (U+2212 too) into authors,
  title, pages; "Front matter" is skipped (not unparsed); PDF `a[href*="/rails/active_storage/blobs/redirect/"]`
  (absolute, `?disposition=inline` kept); abstract `div.trix-content` (optional); volume from the page's "Volume N"
  heading; year = 1930 + volume (96 → 2026). `revisit` 7 days, `reread` 1, expectations min 2, authors 0.9, link 0.9,
  parse 0.9, cadence 12 months.
- `amm-biol`: listing `/contents-on-line/archive/`, tiles `div.product-list div.product`, link `div.title a`, label
  `div.subtitle`, key = the `tx_odcatalog_show[product]` id (else the slug); entries `div.articles ul.list > li`: title
  `h3` (bilingual "English [Czech]" kept verbatim), authors `h4`, PDF `div.files a[href$=".pdf"]`, abstract
  `div.full-text p.complete`; volume, number and date from `div.description h6` ("Volume 110, Number 1-2, 2025 …
  Published on 31 December, 2025"). `revisit` 14 days, `reread` 1, min 3, authors 0.9, link 0.9, parse 1.0 (no regex:
  rate trivially 1), cadence 12 months.

- [ ] **Step 1: Failing tests** — `krListsVolumesNewestFirst`, `krSplitsHeadingsWithMinusSign` (authors, title,
  `pages` `1-19`, year 2026), `krSkipsFrontMatter`, `krAbstractOptional`, `krBrokenHeadingIsUnparsed`;
  `ammKeysByProductId`, `ammReadsAbstractsAndPdfs`, `ammDateFromPublishedOn` (2025-12-31, volume 110, issue `1-2`),
  `ammBilingualTitleVerbatim`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am test -Dtest='KrColeopteraAdapterTest,AmmBiolAdapterTest'` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): HTML adapters for Koleopterologische Rundschau and Acta Musei Moraviae`.

### Task 7: Taiwania (inline JSON and RIS)

**Files:**
- Create: `indexer/.../layer/html/sites/TaiwaniaAdapter.java` (id `taiwania`, base `https://taiwania.ntu.edu.tw`);
  fixtures `html/taiwania/{allissues.html,issue-71-4.html,ris-2112.txt,ris-2113.txt}`
- Test: `TaiwaniaAdapterTest.java`

Rules (research section 3): issues from the inline literal `issues=(\{.*?\});` on `/allissues` (key `<vol>/<issue>`,
URL `/issue/<vol>/<issue>`, date year), plus the static `a[href^="/issue/"]` when the JSON lacks it; newest = max
(vol, issue). Entries: the issue page's `a[href^="/download/tai.…pdf/<id>/issue"]` links give id and file name; each
entry's RIS `/citation/ris/tai.<y>.<v>.<p>.pdf/<id>` gives TI (with `<i>`), AU, AB, PY/DA, VL, IS, SP-EP, DO; article
URL `/abstract/<id>`, PDF the download link. A RIS without TI, AU or DO is unparsed (key = the abstract URL).
`revisit` 1 day, `reread` 1, min 3, authors 0.9, link 1.0, parse 0.95, key pattern
`^10\.6165/tai\.\d{4}\.\d+\.\d+$`, cadence 4 months.

- [ ] **Step 1: Failing tests** — `taiwaniaIssuesFromInlineJson`, `taiwaniaStaticIssueAddedWhenMissing`,
  `taiwaniaEntriesFromRis` (DOI key, italics in the abstract, ISO date), `taiwaniaRisWithoutDoiIsUnparsed`,
  `taiwaniaBrokenInlineJsonFallsBackToStaticLink`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl indexer -am test -Dtest=TaiwaniaAdapterTest` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(indexer): HTML adapter for Taiwania`.

### Task 8: Title-only adapters: Bishop Museum Occasional Papers and Belgian Journal of Entomology

**Files:**
- Create: `indexer/.../layer/html/sites/BishopOpAdapter.java` (id `bishop-op`, base `http://hbs.bishopmuseum.org`;
  confirm the scheme in the dev check), `BjeAdapter.java` (id `bje`, base `https://www.srbe-kbve.be`); fixtures
  `html/bishop-op/bmop.html` (with a BOM, old-style and recent segments, a multi-paper volume),
  `html/bje/{menu.html,year-2026.html}`
- Test: `BishopOpAdapterTest.java`, `BjeAdapterTest.java`; `indexer/src/test/.../layer/html/HtmlLayerIT.java`
  (+ `bjeEntryJoinsItsBlrWork`)

Rules (research sections 7 and 14):
- `bishop-op`: one pseudo-issue (key `all`, URL the listing `/PUBS-ONLINE/bmop.html`, read with `ctx.listing`, so its
  ETag makes an unchanged page a 304); entries are the `<br>` segments (`Groups.segments`) of `p` elements holding
  `a[href^="pdf/op"]`, parsed with the research's segment regex; the volume of a multi-paper `p` from its
  `<strong>Volume N</strong>`; key = the PDF URL. Only segments with a `[published online <date>]` whose year ≥
  `firstYear` are candidates (older formats are neither entries nor unparsed). `revisit` 7 days, `reread` 1, min 1,
  authors 0.9, link 1.0, parse 0.9, cadence 12 months.
- `bje`: issues are the year pages linked from the site menu `a[href^="/cm/belgian-journal-entomology-"]` (key the
  year, year ≥ `firstYear`); entries are `Groups.siblings` of `div.field-name-body div.field-item` starting at an `h3`
  matching `BJE (\d{4}) vol\. (\d+) - (.+)` (year, number as `volume`, authors), whose next `h3` with
  `a[href$=".pdf"]` gives the title (`(17pp)` and the link text removed) and the PDF; key = the PDF URL. `revisit` 7
  days, `reread` 1, min 1, authors 1.0, link 1.0, parse 0.9, cadence 6 months.
- BLR overlap (spec "Going live"): an HTML entry and the same article stored earlier from `BLR` (DOI, same title, year
  and first author) are one work; `WorkUpsert`'s title rule does this, the test only proves it.

- [ ] **Step 1: Failing tests** — `bishopStripsBomAndParsesRecentSegments`, `bishopMultiPaperVolumeNumber`,
  `bishopOldSegmentsIgnored`, `bishopUnparsableRecentSegmentCounted`; `bjeYearPagesFromMenu`,
  `bjePairsAuthorsAndTitles` (italics dropped from the stored title by `TitleText.clean` downstream, kept in the entry),
  `bjeEmptyH3sSkipped`; IT `bjeEntryJoinsItsBlrWork` (one work, sightings `BLR` and `HTML`, the HTML PDF candidate added).
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl indexer -am verify -Dtest='BishopOpAdapterTest,BjeAdapterTest' -Dit.test=HtmlLayerIT`
  FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(indexer): HTML adapters for Bishop Museum Occasional Papers and the Belgian Journal of
  Entomology`.

### Task 9: Docs, ADR-0014, dev check and the full build

**Files:**
- Create: `docs/adr/0014-html-adapters.md` (the decision: code adapters on a shared framework, not a template language;
  the layer's ranks; state and breakage; no seeded routes; title italics out of scope), `docs/archive/dev-checks/m6e-dev-check.md`
- Modify: `CLAUDE.md` (status line: M6e built locally; the `HTML` layer bullet under layered harvesting with the
  properties, the type limit `HARVEST_HTML=2`, the adapter list and how to add one: a `SiteAdapter` bean in
  `layer/html/sites`, synthetic fixtures, an expectations block; the notices `HTML_ADAPTER_BROKEN`/`_QUIET`),
  `.env.example` (`GARRULUS_LAYERS_HTML_ENABLED`, `GARRULUS_LAYERS_HTML_CRON`, `GARRULUS_HTML_PAGES_PER_RUN`)

`m6e-dev-check.md`: local run steps (a journal per adapter added through the admin pages against a local copy is not
possible: the fixtures are synthetic, so locally only the ITs); garrulus.app checklist, **each step with Markus's
go-ahead**: per adapter in the order Koleopterologische Rundschau, Taiwania, Acta Musei Moraviae, then (after the PDF
route is switched on) Bishop Museum and BJE: find or add the journal (ISSN or the ISSN-less form), set the tier, add the
route `{"adapter":"…"}`, watch `VERIFY_ROUTE`, the onboarding pass, the counts and fill rates against the research
section, and the PDFs in the Status page's PDF section.

- [ ] **Step 1:** write the docs.
- [ ] **Step 2:** `$TMPDIR/m.sh verify` (whole build, ITs included) and `cd frontend && npm test && npm run build` →
  PASS.
- [ ] **Step 3:** commit `docs: ADR-0014 HTML adapters, M6e dev check`.

## Verification (end to end)

1. Whole build and frontend green.
2. `HtmlLayerIT` covers a visit end to end against WireMock: works, sightings, PDF candidates, state, a 304, a failure
   twice, a continuation.
3. After deploy (Markus): `docs/archive/dev-checks/m6e-dev-check.md`.
