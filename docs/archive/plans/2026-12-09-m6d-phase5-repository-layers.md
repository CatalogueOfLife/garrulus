# M6d phase 5: the Zenodo, DataCite and J-STAGE layers — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Journals that publish on Zenodo, mint DataCite DOIs or sit on J-STAGE are harvested as route layers like OAI
and Magtech, an OAI route can keep only one journal's records of a shared repository, and the routes the research found
go in.

**Architecture:** Three new `HarvestLayer`s (`ZENODO`, `DATACITE`, `JSTAGE`), each with a small client for its
service, a record mapper to `HarvestedWork`, a `HARVEST_<LAYER>` handler, a `VERIFY_ROUTE` check and a nightly cron.
Everything route-generic (rollout, backfill, coverage, layer health, Routes tab) already works per `Layer` value. The
OAI layer gets a `sourceFilter` on `dc:source`. `web` and the admin UI accept the new route configs; the research's
routes become `routes-seed.tsv` rows plus a one-off admin script for the journals the seed file cannot match.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Postgres 19, WireMock + Testcontainers ITs, React/Mantine +
vitest/msw.

**Spec:** `docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md` (sections "Identifiers", "Repository
layers", "Data from the research", phasing step 5) and ADR-0013. The live API facts this plan relies on are in
`docs/research/2026-12-09-repository-apis.md` (checked 2026-12-09); read the section of your layer before coding.

## Global Constraints

- No migration is needed: layers, schemes and JATS sources are text columns without CHECKs (verify; if one exists,
  add `V17__…`, never edit earlier ones).
- Free, keyless services only. Their base URLs are configured service URLs (`HarvestConfig.SERVICE_URLS`), so the
  crawling policy does not apply to the APIs: `garrulus.zenodo.base-url` (exists, `https://zenodo.org`),
  `garrulus.datacite.base-url` (`https://api.datacite.org`), `garrulus.jstage.base-url`
  (`https://api.jstage.jst.go.jp`). J-STAGE article pages (`www.jstage.jst.go.jp`) are journal-site fetches under the
  crawling policy (robots.txt, 5 s minimum delay).
- Zenodo allows 30 anonymous requests a minute: `garrulus.http.min-interval.zenodo.org` at least `2s` (unless an
  existing setting already spaces it so). Anonymous page size 25, no paging past 10,000 results.
- Layer ranks (lower wins; `Layer(biblioRank, accessRank)`): `DATACITE(2, 3)` (the DOI's own registration agency),
  `JSTAGE(3, 2)` (the publisher's platform, as OAI and Magtech), `ZENODO(4, 4)` (as BLR). `FEED` stays last.
- New work schemes: `ZENODO` (label "Zenodo", a record id, link `https://zenodo.org/records/{v}`) and `JSTAGE`
  (label "J-STAGE", `<cdjournal>/<vol>/<no>/<article code>`, link `https://www.jstage.jst.go.jp/article/{v}/_article`).
  DataCite records carry their DOI only. `BLR` is unchanged; a work in both BLR and a `ZENODO` route joins by DOI.
- JATS abstracts of the new layers carry `abstract_jats_source` `ZENODO`, `DATACITE`, `JSTAGE` (rank 1 in
  `WorkMerger.jatsRank`, like every non-Crossref, non-feed source). HTML descriptions go through
  `FeedAbstracts.toJats(html, title)` (citation lines and teasers dropped, italics kept).
- No PDF is fetched or stored in this phase (phase 3); J-STAGE's `_pdf` links are disallowed by its robots.txt anyway.
- Live crons, UTC, behind `garrulus.harvest.enabled` and the layer switch `garrulus.layers.<layer>.enabled` (default
  true): `garrulus.layers.zenodo-cron` `0 30 5 * * *`, `garrulus.layers.datacite-cron` `0 45 5 * * *`,
  `garrulus.layers.jstage-cron` `0 0 6 * * *`; each enqueues one LIVE job per ACTIVE route (`LayerScheduler.routeJobs`).
- Verification: a route passes when its query names at least one article record; an unknown Zenodo community, an
  empty DataCite prefix or a J-STAGE error answer fails it with the reason. New routes of these layers keep the
  rollout (`VerifyRouteHandler.passed` default rule, not FEED's).
- `web` makes no outbound request for these configs (no URL in them, nothing to resolve).
- Test fixtures: Zenodo and DataCite metadata (CC0) may be trimmed real responses from the research samples
  (`/private/tmp/claude-501/s/301717794116/scratchpad/phase5-samples/`, if still there; else written by hand in the
  same shape); J-STAGE Atom and article pages are synthetic with the same structure and invented text.
- Commits: conventional style as in `git log`, never mentioning Claude, no trailers.

## Review Focus

1. A Zenodo community name that does not exist: Zenodo silently ignores an unknown `communities=` and answers all 8
   million records. Verification must use `/api/communities/<id>/records` (404), and the layer must refuse a
   community whose records answer 404. Test in Task 3 (`unknownCommunityFailsVerificationAndNeverHarvestsAll`).
2. J-STAGE errors arrive as HTTP 200 with `<status>ERR_001</status>` in the body: never read as "no records". Test in
   Task 5 (`errorAnswerIsAProblemNotAnEmptyPage`).
3. A Zenodo article record whose description is only Plazi's citation line ("Name (2022): Title. Faunitaxys 10 (60):
   1-8, DOI: …"): no abstract, the work is `TITLE_ONLY`. Test in Task 3 (`plaziCitationLineIsNoAbstract`).
4. A DataCite prefix shared by several journals (10.83318, the Czech Entomological Society): with `urlHost` only the
   records whose `url` is on that host are stored. Test in Task 4 (`urlHostKeepsOnlyThatJournal`).
5. An OAI repository of many journals without sets (natuurtijdschriften.nl): with `sourceFilter` only records whose
   `dc:source` matches are stored, and a record without `dc:source` is dropped. Test in Task 2
   (`sourceFilterKeepsOnlyMatchingRecords`).

---

### Task 1: Layers and work schemes

**Files:**
- Modify: `store/src/main/java/org/catalogueoflife/garrulus/store/work/Layer.java` (+ `DATACITE(2, 3)`,
  `JSTAGE(3, 2)`, `ZENODO(4, 4)`, javadoc one line each), `store/.../ident/IdScheme.java` (+ `ZENODO`, `JSTAGE`, in
  `ALL`)
- Test: `store/src/test/.../ident/IdSchemeTest.java` (existing or new), `store/src/test/.../work/WorkMergerTest.java`
  (existing)

**Interfaces:**
- Produces: `Layer.ZENODO`, `Layer.DATACITE`, `Layer.JSTAGE`; `IdScheme.ZENODO.normalise(raw)`: digits of a record id,
  also from `https://zenodo.org/records/123`, `https://zenodo.org/record/123`, `oai:zenodo.org:123` → `"123"`;
  `IdScheme.JSTAGE.normalise(raw)`: from `https://www.jstage.jst.go.jp/article/venus/83/1-2/83_KJ00012345678/_article`
  (also `/_article/-char/ja` and a trailing slash) or the bare `venus/83/1-2/83_KJ00012345678` →
  `"venus/83/1-2/83_KJ00012345678"`; null for anything else.

- [ ] **Step 1: Failing tests** — `zenodoIdFromUrlsAndOai`, `jstageIdFromArticleLinks` (the cases above, and `null`
  for `https://example.org/x`), `newLayersRankBetweenTheOthers` (`DATACITE.biblioRank() < OAI.biblioRank()`,
  `JSTAGE.accessRank() == OAI.accessRank()`, `ZENODO.biblioRank() < FEED.biblioRank()`),
  `zenodoJatsReplacesFeedJats` (WorkMerger: stored FEED JATS, incoming ZENODO JATS → ZENODO wins; stored ZENODO JATS,
  incoming FEED → ZENODO stays).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl store -am test -Dtest='IdSchemeTest,WorkMergerTest'` → FAIL.
- [ ] **Step 3:** implement. Grep the whole repository for lists of layers that should know the new ones
  (`Layer.values()` users are fine; a hand-written list such as `RouteConfigCheck.LAYERS` or `ROUTE_LAYERS` is Task 6's)
  and for a CHECK on `abstract_jats_source`/layer columns in the migrations (none expected).
- [ ] **Step 4:** same command → PASS; `$TMPDIR/m.sh -pl indexer -am test -Dtest='*Coverage*,*LayerHealth*'` → PASS.
- [ ] **Step 5:** commit `feat(store): the ZENODO, DATACITE and JSTAGE layers and the ZENODO and JSTAGE work ids`.

### Task 2: OAI `sourceFilter`

**Files:**
- Modify: `indexer/.../layer/oai/OaiRecordMapper.java` (+ `static List<String> sources(OaiRecord r)`: the
  `dc:source` values, stripped), `indexer/.../layer/oai/OaiLayer.java` (the filter next to the `issns` one; class
  javadoc), `indexer/.../route/VerifyRouteHandler.java` (an OAI config whose `sourceFilter` does not compile fails:
  "sourceFilter is not a valid regular expression"), `web/.../api/RouteConfigCheck.java` (OAI: `sourceFilter`, when
  present, a string of at most 200 characters that compiles, else 400 "sourceFilter …")
- Test: `indexer/src/test/.../layer/oai/OaiLayerTest.java` or the existing OAI layer IT, `OaiRecordMapperTest`,
  `web/src/test/.../api/RouteConfigCheckTest.java`

**Interfaces:**
- Consumes: nothing new. Produces: OAI route config key `"sourceFilter"`: a Java regex, matched case-insensitively
  with `find()` against each `dc:source`; a record is kept when any value matches. Applied before `issns` (both must
  pass when both are set). Example `{"base":"https://natuurtijdschriften.nl/oai","prefix":"oai_dc",
  "sourceFilter":"^Cainozoic Research\\b","issns":["1570-0399"]}`; with `sourceFilter` set, `issns` is not used as a
  filter (natuurtijdschriften records carry no ISSN) — document that in the javadoc and CLAUDE.md.

- [ ] **Step 1: Failing tests** — `sourcesReadFromDublinCore`, `sourceFilterKeepsOnlyMatchingRecords` (records with
  `dc:source` "Cainozoic Research vol. 23 no. 1", "Gorteria vol. 45", and none; filter `^Cainozoic Research\b` → only the
  first stored), `sourceFilterTakesPrecedenceOverIssns`, `invalidSourceFilterRefused` (web, `"(("` → 400 text starting
  "sourceFilter"), `invalidSourceFilterFailsVerification`.
- [ ] **Step 2:** run them → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** commit `feat: an OAI route can keep one journal's records by dc:source`.

### Task 3: The `ZENODO` layer

**Files:**
- Modify: `indexer/.../layer/blr/ZenodoClient.java` (new methods; BLR's stay as they are)
- Create: `indexer/.../layer/zenodo/ZenodoRecords.java`, `ZenodoLayer.java`, `HarvestZenodoHandler.java`
- Modify: `indexer/.../route/VerifyRouteHandler.java` (`case "ZENODO"`), `indexer/.../layer/LayerScheduler.java`
  (`zenodo()` cron), `indexer/src/main/resources/application.yml` (`garrulus.layers.zenodo.enabled`, `zenodo-cron`,
  the min interval), `HarvestConfig` only if the Zenodo base URL is not yet among the service URLs
- Test: `indexer/src/test/.../layer/zenodo/ZenodoRecordsTest.java`, `ZenodoLayerIT.java` (WireMock, pattern of
  `MagtechLayerIT`/`FeedLayerIT`), `VerifyRouteHandlerIT` (new cases), `LayerSchedulerTest`

**Interfaces:**
- Consumes: `Layer.ZENODO`, `IdScheme.ZENODO` (Task 1), `FeedAbstracts.toJats`, `LicencePolicy`.
- Produces:
  - Route config `{"community":"zoonova"}`, `{"journalTitle":"Basteria"}` or both (both: AND). (The spec's raw
    `"query"` is replaced by `journalTitle`, the one query the research needed; no Lucene syntax in route configs.)
  - `ZenodoClient.articles(@Nullable String community, @Nullable String journalTitle, LocalDate from,
    @Nullable LocalDate until, int page) -> ZenodoPage`: `GET <base>/api/records` (or `/api/communities/<c>/records`
    when a community is given — the endpoint that 404s for an unknown community) with
    `Accept: application/vnd.inveniordm.v1+json`, `type=publication&subtype=article`, `sort=newest`, `size=25`,
    `page`, `q=created:[<from> TO <until or *>]` plus ` AND custom_fields.journal\:journal.title:"<title>"` when given
    (quotes in the title escaped). 404 → `HttpProblem` not retryable, "Zenodo community <c> does not exist"; 429/5xx
    retryable.
  - `ZenodoClient.communityExists(String community) -> boolean` and `articleCount(community, journalTitle) -> long`
    (size 1, total hits) for verification.
  - `ZenodoRecords.toHarvested(JsonNode record, long sourceId, LicencePolicy licences) -> @Nullable HarvestedWork`
    (RDM shape): DOI = `pids.doi.identifier` (also a Zenodo `10.5281/zenodo.*` DOI when it is the record's only one),
    else a `related_identifiers` DOI with `relation_type.id` `isidenticalto` or `isversionof`; ids DOI and `ZENODO`
    (`id`); title (`TitleText.clean`); creators `person_or_org.name` as the stored authors JSON; date
    `metadata.publication_date` (a full date, else the year only); volume, issue, pages from
    `custom_fields["journal:journal"]`; licence from `metadata.rights[].id` (and `props.url`) through `LicencePolicy`;
    abstract `FeedAbstracts.toJats(metadata.description, title)` with `abstract_jats_source` `ZENODO`; type `article`.
    Null for a record without a title.
  - `ZenodoLayer implements HarvestLayer` (route job; position = page number; next page while Zenodo offers one and
    `page * 25 < 10000`; at the cap the job ends with a WARN naming the route: route-sized sets stay far below it).
  - `HarvestZenodoHandler extends LayerHarvestHandler` with `lastPage` → `RouteLifecycle.lastPage` (as
    `HarvestMagtechHandler`).
  - `VerifyRouteHandler` `ZENODO`: config needs `community` or `journalTitle` ("community or journalTitle is needed in
    the route config"); a community that does not exist fails ("Zenodo community <c> does not exist"); zero article
    records fail ("Zenodo has no article records for this route").

- [ ] **Step 1: Failing tests** — `ZenodoRecordsTest`: `zoonovaRecordMapped` (DOI, ZENODO id, volume/issue/pages, CC BY
  licence, abstract JATS source ZENODO), `externalDoiPreferred` (`pids.doi.provider` external `10.57800/…`),
  `plaziCitationLineIsNoAbstract`, `yearOnlyDate`. `ZenodoLayerIT`: `communityRouteStoresArticlesWithAbstracts`
  (request asserted: community endpoint, the Accept header, `type=publication&subtype=article`, `created:[` window),
  `journalTitleRouteQueriesTheTitle`, `knownBlrWorkJoinsByDoi` (a BLR work with that DOI exists → one work, both ids,
  ZENODO sighting), `unknownCommunityFailsVerificationAndNeverHarvestsAll` (404 → verification BROKEN with the reason; a
  harvest page fails, no request to `/api/records?communities=`), `pagesUntilZenodoOffersNoNext`.
  `LayerSchedulerTest`: `zenodoCronEnqueuesActiveRoutes`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dtest='ZenodoRecordsTest,LayerSchedulerTest'
  -Dit.test='ZenodoLayerIT,VerifyRouteHandlerIT'` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS, plus `-Dit.test='BlrLayerIT'` (BLR untouched) → PASS.
- [ ] **Step 5:** commit `feat(indexer): the ZENODO layer: journals publishing on Zenodo, by community or title`.

### Task 4: The `DATACITE` layer

**Files:**
- Create: `indexer/.../layer/datacite/DataCiteClient.java`, `DataCiteRecords.java`, `DataCiteLayer.java`,
  `HarvestDataCiteHandler.java`
- Modify: `indexer/.../HarvestConfig.java` (`garrulus.datacite.base-url` in `SERVICE_URLS`), `application.yml`
  (`garrulus.datacite.base-url: https://api.datacite.org`, `garrulus.layers.datacite.enabled`, `datacite-cron`),
  `VerifyRouteHandler` (`case "DATACITE"`), `LayerScheduler` (`datacite()`)
- Test: `DataCiteRecordsTest.java`, `DataCiteLayerIT.java`, `VerifyRouteHandlerIT`, `LayerSchedulerTest`

**Interfaces:**
- Consumes: `Layer.DATACITE` (Task 1), `FeedAbstracts.toJats`, `LicencePolicy`.
- Produces:
  - Route config `{"prefix":"10.48716"}` or `{"client":"shf.croaa"}` (one of the two), optional `"query"` (passed as
    DataCite's `query`, ANDed with the window), `"types"` (resourceTypeGeneral values kept, default
    `["JournalArticle","Text"]`, filtered on our side: Faunitaxys registers `Text`), `"urlHost"` (keep only records
    whose `attributes.url` host is that host or a subdomain of it: a prefix shared by several journals).
  - `DataCiteClient.page(String prefixOrClientParam, …, LocalDate from, @Nullable LocalDate until,
    @Nullable String cursorUrl) -> DataCitePage(List<JsonNode> records, @Nullable String next, long total)`:
    `GET <base>/dois?prefix=…|client-id=…&query=updated:[<from>T00:00:00Z TO <until or *>]…&page[cursor]=1&page[size]=200`,
    `Accept: application/vnd.api+json`; the next position is `links.next` (an absolute URL of the same base; refuse
    any other host). Build URLs with brackets percent-encoded.
  - `DataCiteRecords.toHarvested(JsonNode record, long sourceId, LicencePolicy licences, Set<String> types,
    @Nullable String urlHost) -> @Nullable HarvestedWork`: DOI (`attributes.doi`); the first title without
    `titleType` (its `lang` as `titleLang`; a `TranslatedTitle` becomes a PARALLEL `TextIn`); creators `name`; date:
    `dates[]` `Issued` (full date when given), else `publicationYear` (year only); container `volume`, `issue`,
    `firstPage`-`lastPage`; licence from `rightsList[].rightsUri`, then `rightsIdentifier`; abstract from
    `descriptions[]` `descriptionType` `Abstract` through `FeedAbstracts.toJats`, source `DATACITE`. Null when the type,
    the `urlHost` or a missing title rules it out (counted as skipped).
  - `VerifyRouteHandler` `DATACITE`: `prefix` or `client` needed; zero records (after `types`/`urlHost`, first page)
    fail ("DataCite has no matching records for this route").

- [ ] **Step 1: Failing tests** — `DataCiteRecordsTest`: `faunitaxysTextRecordWithAbstract` (Issued date, CC BY,
  abstract source DATACITE), `journalArticleWithYearOnly`, `typeFilterSkipsDatasets`, `urlHostKeepsOnlyThatJournal`.
  `DataCiteLayerIT`: `prefixRouteFollowsCursorPages` (two pages via `links.next`; requests asserted: `prefix=`,
  `updated:[` window, `page[cursor]`), `clientRouteUsesClientId`, `foreignNextLinkRefused`, `emptyPrefixFailsVerification`.
  `LayerSchedulerTest`: `dataciteCronEnqueuesActiveRoutes`.
- [ ] **Step 2–4:** run → FAIL, implement, → PASS (same command shape as Task 3).
- [ ] **Step 5:** commit `feat(indexer): the DATACITE layer: journals with DataCite DOIs, by prefix or client`.

### Task 5: The `JSTAGE` layer

**Files:**
- Create: `indexer/.../layer/jstage/JStageClient.java` (WebAPI Atom, StAX, DTDs off), `JStageRecords.java`,
  `JStageLayer.java`, `HarvestJStageHandler.java`
- Modify: `HarvestConfig` (`garrulus.jstage.base-url`), `application.yml` (`garrulus.jstage.base-url:
  https://api.jstage.jst.go.jp`, `garrulus.jstage.page-requests-per-run: 50`, `garrulus.layers.jstage.enabled`,
  `jstage-cron`), `indexer/.../layer/ArticlePages.java` (`ABSTRACT_KEYS` + `abstract`, the `<meta name="abstract">`
  J-STAGE writes; after the existing keys), `VerifyRouteHandler` (`case "JSTAGE"`), `LayerScheduler` (`jstage()`),
  `indexer/.../lang/LanguageDecider.java` (`DECLARED_ORDER` + `JSTAGE` after `MAGTECH`)
- Test: `JStageClientTest.java`, `JStageRecordsTest.java`, `JStageLayerIT.java`, `ArticlePagesTest`,
  `VerifyRouteHandlerIT`, `LayerSchedulerTest`

**Interfaces:**
- Consumes: `Layer.JSTAGE`, `IdScheme.JSTAGE` (Task 1), `ArticlePages.read`, `TextLookupMapper` (as `FeedLayer`).
- Produces:
  - Route config `{"cdjournal":"venus"}` (lower-case letters and digits).
  - `JStageClient.search(String cdjournal, int pubYearFrom, int start, int count) -> JStagePage(List<JStageEntry>
    entries, long total)`: `GET <base>/searchapi/do?service=3&cdjournal=…&pubyearfrom=…&start=…&count=100`; a body
    whose `<status>` is not `0` is an `HttpProblem` (not retryable) carrying the status and message
    ("J-STAGE answered ERR_001: …"); 5xx/429 retryable. `JStageEntry`: English and Japanese article title, article
    link, DOI (`prism:doi`), volume, number, starting/ending page, `pubyear`, author names (English, else Japanese),
    `cdjournal`.
  - `JStageRecords.toHarvested(JStageEntry e, @Nullable PageMeta page, long sourceId) -> HarvestedWork`: ids DOI (JaLC,
    when given), `JSTAGE` (from the link), `URL` (the link, `WebUrls`); title English when given, with the Japanese
    title as an ORIGINAL `TextIn` (`ja`) and `titleLang` `en`; Japanese alone → title `ja`; year from `pubyear`, the
    page's `citation_publication_date`/`citation_date` when given; volume, issue, pages; abstract from the page
    (`PageMeta.abstractHtml` → `FeedAbstracts.toJats`, source `JSTAGE`, its language from the page when stated);
    declared language the page's `citation_language`. No licence (J-STAGE states none in the API), no PDF link.
  - `JStageLayer`: one job reads every page of `pubyearfrom` = the job's `from` year (entries after `until`'s year
    dropped); position = the next `start`. Page reads: an entry whose work is unknown, or known without an abstract,
    gets one `ArticlePages.read` of its link, at most `garrulus.jstage.page-requests-per-run` per job and each work at
    most once in 180 days (`text_lookup` `JSTAGE_PAGE`, as the feed layer's `FEED_PAGE`); a refused or unreadable page
    stores the entry from the API alone; an outage ends the job's page reads (the next run reads again).
  - `VerifyRouteHandler` `JSTAGE`: `cdjournal` needed; a J-STAGE error or zero entries over all years fail with the
    status message.
- Note for the ADR (Task 7): J-STAGE asks to be told before commercial use of the WebAPI; Garrulus is not commercial.
  The terms page was not found by the research: Markus checks it before the first live run (dev check).

- [ ] **Step 1: Failing tests** — `JStageClientTest`: `entriesParsed` (both titles, link, DOI, pages, authors, total),
  `errorAnswerIsAProblemNotAnEmptyPage` (`ERR_001` in a 200), `doctypeRefused`. `JStageRecordsTest`:
  `englishTitleWithJapaneseOriginal`, `japaneseOnly`, `pageAbstractAndLanguage`. `ArticlePagesTest`:
  `abstractMetaRead` (`<meta name="abstract" content="…">`). `JStageLayerIT`: `routeStoresEntriesAndReadsPages`
  (robots.txt of the page host allows `/article/`, disallows `/*_pdf`; page abstract stored), `pageBudgetLimitsReads`
  (3 entries, budget 2 → 2 page requests; second run reads the third, not the first two),
  `knownWorkWithAbstractReadsNoPage`, `unknownCdjournalFailsVerification`. `LayerSchedulerTest`:
  `jstageCronEnqueuesActiveRoutes`.
- [ ] **Step 2–4:** run → FAIL, implement, → PASS.
- [ ] **Step 5:** commit `feat(indexer): the JSTAGE layer: J-STAGE journals by journal code, abstracts from the article page`.

### Task 6: Admin routes and forms for the new layers

**Files:**
- Modify: `web/.../api/RouteConfigCheck.java` (`LAYERS` + `ZENODO`, `DATACITE`, `JSTAGE`; their config rules below),
  `web/src/main/resources/static/api/openapi.yaml` (layer lists in text), `frontend/src/pages/admin/adminUi.tsx`
  (`ROUTE_LAYERS`, `CONFIG_EXAMPLE`: `ZENODO: '{"community":"…"}'`, `DATACITE: '{"prefix":"10.…"}'`,
  `JSTAGE: '{"cdjournal":"…"}'`), any other hand-written layer list the grep of Task 1 found in `frontend/src`
  (layer health, contribution and Routes filters)
- Test: `web/src/test/.../api/RouteConfigCheckTest.java`, `AdminRouteControllerIT.java`,
  `frontend/src/pages/admin/AdminJournalPage.test.tsx` (or `AdminRoutesPage.test.tsx`)

**Interfaces:**
- Config rules (400 with the message): `ZENODO` needs `community` (`[a-z0-9_-]{1,100}`) or `journalTitle` (a string,
  at most 200 characters); `DATACITE` needs exactly one of `prefix` (`10\.\d{4,9}`) or `client` (`[a-z0-9.-]{1,100}`),
  `types` an array of strings when given, `urlHost` a host name when given; `JSTAGE` needs `cdjournal`
  (`[a-z0-9]{1,50}`). No DNS check for these (no URL).

- [ ] **Step 1: Failing tests** — `zenodoConfigNeedsCommunityOrTitle`, `dataciteNeedsPrefixOrClient`,
  `dataciteRejectsBothPrefixAndClient`, `jstageNeedsCdjournal`, `adminAddsZenodoRoute` (IT: 202, PENDING, VERIFY_ROUTE
  queued), frontend `offersTheNewLayers` (the layer select lists ZENODO, DATACITE, JSTAGE; choosing one shows its
  example).
- [ ] **Step 2–4:** run → FAIL (`$TMPDIR/m.sh -pl web -am verify -Dtest=RouteConfigCheckTest
  -Dit.test=AdminRouteControllerIT`, `cd frontend && npm test -- AdminJournalPage`), implement, → PASS.
- [ ] **Step 5:** commit `feat: Zenodo, DataCite and J-STAGE routes in the admin forms`.

### Task 7: The research's routes, docs and the full build

**Files:**
- Modify: `indexer/src/main/resources/routes-seed.tsv` (sections "Research 2026-12-09: OAI", "… Zenodo",
  "… DataCite", "… J-STAGE", "… feeds"; rows below)
- Create: `scripts/m6d-research-journals.sh` (one-off, run by Markus after deploy with his go-ahead): needs
  `GARRULUS_URL` and `ADMIN_TOKEN` from the environment (never written in the file); (1) adds the research journals
  with an ISSN that Garrulus lacks (`POST /api/admin/sources {"issn","title","tier":"CORE"}`; a 409 means it is known,
  fine), (2) adds the ISSN-less ones with their route (`{"title","homepage","tier":"CORE","route":{…}}`), (3) enqueues
  `SEED_ROUTES`; prints each answer. `set -euo pipefail`, `curl --fail-with-body`, a `--dry-run` flag that only prints.
- Modify: `docs/adr/0013-feeds-and-crawling-policy.md` (amendment "Phase 5": the three layers, ranks, the
  `journalTitle` and `urlHost` config choices, verification rules, J-STAGE's abstract from the page and its
  non-commercial note, OAI `sourceFilter`), `CLAUDE.md` (layer list and crons, the new config keys, schemes, service
  base URLs, `sourceFilter`, the script), `docs/archive/dev-checks/m6d-dev-check.md` (section "Phase 5": local run with WireMock-backed
  ITs; garrulus.app checklist, each step with Markus's go-ahead: check the J-STAGE WebAPI terms, run the script with
  `--dry-run` then for real, `VERIFY_ROUTE` outcomes on the admin Routes tab, the first ONBOARDING passes, coverage rows
  of the new layers after a week), the spec's status line (phase 5 built)

Seed rows (ISSNs as in the research table; configs as checked live, `docs/research/2026-12-09-repository-apis.md`):
- OAI: TILS Taxonomic Report `2643-4806,2643-4776` `{"base":"https://digitalcommons.unl.edu/do/oai/","set":"publication:taxrpt","prefix":"oai_dc","issns":[…]}`;
  Baltic J. Coleopterology `1407-8619` (`https://bjc.sggw.edu.pl/oai`, set `bjc`); Erforschung biologischer Ressourcen
  der Mongolei `0440-1298` (`https://digitalcommons.unl.edu/do/oai/`, set `publication:biolmongol`); Nemus
  `1697-2694,2386-3803` (`https://raco.cat/index.php/Nemus/oai`, set `Nemus`); Biologia Serbica `2334-6590,2334-766X`
  (`https://journal.pmf.uns.ac.rs/index.php/biologiaserbica/oai`, set `biologiaserbica`); Amphibian & Reptile
  Conservation `1525-9153` (`https://amphibian-reptile-conservation.org/manuscript/index.php/arc/oai`, set `arc`);
  Cainozoic Research `1570-0399` and Gorteria `2542-8578,0017-2294` (`https://natuurtijdschriften.nl/oai`, no set,
  `sourceFilter` `^Cainozoic Research\b` / `^Gorteria\b`).
- ZENODO: ZooNova `1759-0116,2517-2751` `{"community":"zoonova"}`; Faunitaxys `2269-6016,2970-4960`
  `{"community":"faunitaxys"}`; Cactologia Phantastica `2590-3403` `{"community":"cactologia"}`; Iberus `0212-3010`
  `{"community":"ibermalaco","journalTitle":"Iberus"}`; Cathaica `2755-9653,2755-9661` `{"community":"cathaica"}`;
  Basteria `0005-6219`, Journal of Biodiversity and Conservation `2457-0761`, Besoiro `1267-2157`, Halteres
  `0973-1555,2348-7372`, Journal of the Ocean Science Foundation `1937-7835`, Annals of the Upper Silesian Museum in
  Bytom `2544-039X,0867-1966` (each `{"journalTitle":"<title as in the research counts>"}`).
- DATACITE: Faunitaxys `{"prefix":"10.57800"}`; Bull. Soc. Herpétologique de France `0754-9962` `{"prefix":"10.48716"}`;
  Klapalekiana `1210-6100` `{"prefix":"10.83318","urlHost":"klapalekiana.cz"}`; PalmArbor `2690-3245`
  `{"prefix":"10.21414","types":["JournalArticle"]}`.
- JSTAGE: Japanese J. Systematic Entomology `1341-1160,2759-9884` `jjsystent`; Venus `1348-2955,2189-7697` `venus`;
  Acta Phytotax. Geobot. `1346-7565,2189-7042` `apg`; Edaphologia `0389-1445,2189-8499` `edaphologia`; Bull. NMNS Ser. A
  `1881-9052,2434-091X` `bnmnszool`; Journal of Protistology `2433-412X` `jop`.
- FEED: Giornale Italiano di Entomologia `0392-7296`, Ephemera `3077-8549`, Richardiana `1626-3596`, Suara Serangga
  Papua `1978-9807`, Botanicheskii Zhurnal `0006-8136,2658-6339`, Taxonomy and Biosystematics `3115-9001` (URLs from the
  research table).
- The script's ISSN-less journals: Catharsius La Revue (ZENODO `journalTitle` "Catharsius La Revue"), Geomare Zoologica,
  Zoolentia (ZENODO `journalTitle`), Bulletin of the National Museum of Natural History, Malta (OAI
  `https://www.um.edu.mt/library/oar/oai/request`, set `com_123456789_125980`), Monografies de la Societat d'Història
  Natural de les Balears (OAI `https://ibdigital.uib.es/greenstone/oaiserver`, set `monografiesHistoriaNatural`); each
  with a homepage the implementer takes from the research TSV (a journal without one there: its Zenodo or repository
  page). Titles of the ISSN journals for step (1) from the research table.

- [ ] **Step 1: Failing test** — `SeedRoutesHandlerTest` (or the existing seed test): `seedFileParses` (every row has
  valid ISSNs, a known layer and a config `RouteConfigCheck`-style valid for its layer; no duplicate ISSN-layer pair).
- [ ] **Step 2:** run → FAIL on the new rows until written; write rows, script, docs. `bash -n
  scripts/m6d-research-journals.sh` and `scripts/m6d-research-journals.sh --dry-run` (with dummy env) print the calls.
- [ ] **Step 3:** full build: `$TMPDIR/m.sh verify -Dfailsafe.runOrder=alphabetical`; `cd frontend && npm test && npm
  run build` → all green.
- [ ] **Step 4:** commit `feat: the research's Zenodo, DataCite, J-STAGE, OAI and feed routes` (seed, script) and
  `docs: M6d phase 5 in ADR-0013, CLAUDE.md and the dev check`.

## Verification (end to end)

1. `mvn -B verify` (alphabetical IT order) and the frontend tests and build green.
2. Locally (indexer 18081, web 18080, harvest switch off), with Markus's go-ahead for the live services: add a CORE
   journal with a `ZENODO` `{"community":"zoonova"}` route, a `DATACITE` `{"prefix":"10.48716"}` route and a `JSTAGE`
   `{"cdjournal":"venus"}` route through the admin journal page; each `VERIFY_ROUTE` passes; a by-hand
   `HARVEST_<LAYER>` ONBOARDING job stores works with the layer's sighting and ids; a second run adds no duplicates.
3. After deploy (Markus): the phase 5 dev-check list.
