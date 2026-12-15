# M6d phase 3: the PDF content route — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Works without structured full text get it from a PDF: every layer and route records the PDF links it sees,
a new `PDF` content route fetches the best one under the crawling policy (never from a TDM-reserved site), stores it
(open and closed trees), converts it with GROBID and hands the TEI to the finder; a landing-page fallback finds a PDF
link for live works no source named one for.

**Architecture:** V20 adds `work_pdf_link` (candidates), `work_pdf` (stored files) and the CHECK values. Layers and
the OpenAlex/Crossref paths carry `PdfCandidate`s to the place that upserts the work, which writes them. `PdfRoute`
(a `ContentRoute`, `@Order(5)`) tries candidates in rank order, then the landing-page fallback, through `PoliteHttp`;
`PdfStore` writes `pdf-open/`/`pdf-closed/` under the blobs dir; `GrobidPdfClient` (moved to `content/pdf`) converts;
`TeiConverter` makes the document. Lifecycle tasks keep the trees in step with licences and TDM reservations.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), WireMock + Testcontainers ITs, React/Mantine + vitest/msw.

**Spec:** `docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md`, section "PDF content route" (amended
2026-12-10: candidates from every route, landing-page fallback for live works) and "Crawling policy".

## Global Constraints

- Migration `V20__pdf_route.sql`; never edit earlier migrations; `web` validates the schema.
- A PDF is never fetched from a host with a TDM reservation (`PoliteHttp.tdmReserved(uri)`, `tdm-reservation: 1` header
  or meta) or a `search=no` opt-out (`CrawlRefused.SEARCH_OPT_OUT`); a reservation seen on the PDF response itself means
  the bytes are discarded, not stored.
- Closed PDFs (`pdf-closed/`) are never served, linked or read by `web`; only the indexer reads them. Full text is
  served only for an open licence, as today.
- Free only; no keys. User-Agent unchanged. Never fetch zobodat.at (excluded host) or any real site in tests.
- Properties (env in brackets), defaults: `garrulus.content.pdf.enabled` (`GARRULUS_CONTENT_PDF_ENABLED`, true; the
  route is also off without a GROBID URL), `garrulus.content.pdf.grobid-url` (`GARRULUS_GROBID_URL`, blank),
  `garrulus.content.pdf.max-bytes` (104857600), `garrulus.content.pdf.daily-cap` (`GARRULUS_CONTENT_PDF_DAILY_CAP`,
  5000), `garrulus.content.pdf.host-refusals` (5), `garrulus.content.pdf.max-store-bytes` (blank = off),
  `garrulus.content.pdf.landing.enabled` (`GARRULUS_CONTENT_PDF_LANDING_ENABLED`, true),
  `garrulus.content.pdf.landing.daily-cap` (`GARRULUS_CONTENT_PDF_LANDING_DAILY_CAP`, 2000).
- `docs/merge-ranks.md` unchanged (no `Layer`/`WorkMerger` change). Commit on `main`, conventional messages, never
  mentioning Claude, no trailers.

## Review Focus

1. A candidate URL that redirects to an HTML login page or a bot challenge (200 `text/html`): "no PDF" for that
   candidate, next candidate tried, no error, no store. Test `htmlAnswerIsNoPdf` in Task 4.
2. A PDF response carrying `tdm-reservation: 1` (first time the host says so): bytes discarded, nothing stored, the
   host skipped from then on. Test `reservationOnTheResponseDiscardsThePdf` in Task 4.
3. The same PDF reached by two works (a supplement, a whole issue): one file per tree (deduplicated by sha256), two
   `work_pdf` rows. Test `samePdfTwoWorksOneFile` in Task 4.
4. A work whose licence turns open after its PDF was stored closed: the sweep moves the file and its TEI to
   `pdf-open/` and the row's store; the reverse too. Test `licenceChangeMovesTheFile` in Task 6.
5. GROBID answers 500/204 for an unreadable PDF: the PDF stays stored, the candidate's outcome is `UNREADABLE`, the
   next candidate is tried; GROBID down (connection refused/503) defers the task 30 minutes without an attempt. Tests
   `unreadablePdfKeptAndNextTried`, `grobidDownDefers` in Task 4.

---

### Task 1: Schema V20 and mappers

**Files:**
- Create: `store/src/main/resources/db/migration/V20__pdf_route.sql`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/content/PdfCandidate.java`, `PdfLinkMapper.java` (+`.xml`), `WorkPdf.java`, `WorkPdfMapper.java` (+`.xml`)
- Modify: `store/.../crawl/CrawlHost.java`, `CrawlHostMapper.java/.xml`, `indexer/.../work/MergeWorksHandler.java` (both `moveAll` next to `contents.moveContents`; test in `MergeWorksHandlerIT`)
- Test: `store/src/test/.../content/PdfLinkMapperIT.java`, `WorkPdfMapperIT.java`, `crawl/CrawlHostMapperIT.java`

V20:
- `work_pdf_link (work_id bigint NOT NULL REFERENCES work ON DELETE CASCADE, url text NOT NULL, origin text NOT NULL,
  licence text, repository boolean NOT NULL DEFAULT false, first_seen timestamptz NOT NULL DEFAULT now(), last_try
  timestamptz, outcome text, PRIMARY KEY (work_id, url))`.
- `work_pdf (work_id bigint NOT NULL REFERENCES work ON DELETE CASCADE, sha256 text NOT NULL, url text NOT NULL, bytes
  bigint NOT NULL, store text NOT NULL CHECK (store IN ('OPEN','CLOSED')), licence text, fetched_at timestamptz NOT
  NULL DEFAULT now(), PRIMARY KEY (work_id, sha256))` + index on `sha256` and on `(store, fetched_at)`.
- `content.route` CHECK gains `PDF`; `admin_notice` kind CHECK gains `PDF_STORE_FULL` (drop and re-add the named
  constraints).
- `crawl_host`: `pdf_refusals integer NOT NULL DEFAULT 0`, `pdf_skip_until timestamptz`.
- Seed: insert a candidate (origin `OPENALEX`, licence = work.license) for every work whose `best_oa_url` path ends in
  `.pdf` (case-insensitive) or contains `/download/pdf` or `/pdf/`.

**Interfaces (produces):**
- `record PdfCandidate(String url, String origin, @Nullable String licence, boolean repository)`; origins: `OPENALEX`,
  `CROSSREF`, `OAI`, `EUROPEPMC`, `FEED`, `PAGE`, `MAGTECH`, `ZENODO`, `DATACITE`, `LANDING`.
- `PdfLinkMapper`: `int addAll(long workId, List<PdfCandidate> candidates)` (normalised by the caller; ON CONFLICT
  keeps the row, fills a null licence, ORs `repository`); `List<WorkPdfLink> forWork(long workId)`;
  `int setOutcome(long workId, String url, String outcome)` (sets `last_try = now()`); `boolean hasCandidates(long workId)`;
  `List<Long> workIdsWithUntriedCandidates(long afterId, int limit)` (works not FULLTEXT with a candidate whose
  `last_try` is null), `int moveAll(long from, long to)` (work merges: called next to every `ContentMapper.moveContents` call; a URL the survivor has is dropped).
- `record WorkPdfLink(long workId, String url, String origin, @Nullable String licence, boolean repository, @Nullable Instant lastTry, @Nullable String outcome)`.
- `WorkPdfMapper`: `int insert(WorkPdf p)` (ON CONFLICT DO NOTHING), `List<WorkPdf> forWork(long workId)`,
  `long countSha(String sha256, String store)`, `List<WorkPdf> mismatchedStores(Set<String> openLicences, int limit)`
  (rows whose store disagrees with the work's current licence), `int setStore(long workId, String sha256, String store)`,
  `List<WorkPdf> closedOnHosts(List<String> hosts)`, `int moveAll(long from, long to)` (next to `moveContents`, as above), `int delete(long workId, String sha256)`, `record StoreSize(String store, long files, long bytes)` and `List<StoreSize> sizes()`, `long bytesSince(Instant since)`.
- `record WorkPdf(long workId, String sha256, String url, long bytes, String store, @Nullable String licence, @Nullable Instant fetchedAt)`.
- `CrawlHostMapper`: `int pdfRefused(String hostKey, int max, Instant skipUntil)` (increments; at `max` sets
  `pdf_skip_until` and resets the count), `int pdfAccepted(String hostKey)` (resets), `@Nullable Instant pdfSkipUntil(String hostKey)`,
  `List<String> tdmReservedHosts()`.

- [ ] **Step 1: Failing ITs** — `addAllKeepsOneRowPerUrlAndFillsLicence`, `outcomeSetsLastTry`, `untriedCandidatesOfWorksWithoutFullText`,
  `seedMigrationTurnsPdfBestOaUrlIntoACandidate` (insert a work with `best_oa_url` `…/article.PDF` before running the
  V20 seed SQL as a statement, or assert via a fresh schema fixture), `insertIsIdempotent`, `mismatchedStoresFollowTheLicence`,
  `sizesPerStore`, `pdfRefusalsSkipAfterMax`, `contentRouteAllowsPdf`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl store -am verify -Dit.test='PdfLinkMapperIT,WorkPdfMapperIT,CrawlHostMapperIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** migration, records, mappers.
- [ ] **Step 4:** same → PASS; `$TMPDIR/m.sh -pl web -am verify -Dit.test=SchemaCheckIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] **Step 5:** commit `feat(store): PDF candidates, stored PDFs and host refusals (V20)`.

### Task 2: Candidates from OpenAlex and Crossref

**Files:**
- Modify: `indexer/.../openalex/OpenAlexWorks.java` (SELECT adds `locations`; every location's `pdf_url` with its
  `license` and `source.type == "repository"`), `indexer/.../openalex/WorkRecord.java` (+ `List<PdfCandidate> pdfCandidates`),
  `indexer/.../crossref/CrossrefClient.java` (SELECT adds `link`), `indexer/.../crossref/CrossrefWorks.java` (`link[]`
  with `content-type` `application/pdf`, any `intended-application`; licence = the work's), every caller that upserts a
  `WorkRecord` (OpenAlex harvest/`WorksPager`, `OpenAlexRecheckHandler`, `BackfillFileHandler`, `CrossrefHarvestHandler`,
  the Crossref history layer): after the upsert returns the work id, `pdfLinks.addAll(id, normalised candidates)`
- Create: `indexer/.../content/pdf/PdfLinks.java`
- Test: `OpenAlexWorksTest`, `CrossrefWorksTest`, one IT that harvests an OpenAlex page and a Crossref page and finds the
  candidates (extend `OpenAlexHarvestHandlerIT` and `CrossrefHarvestHandlerIT`), `BackfillFileIT` (snapshot records carry `locations`)

**Interfaces:**
- Consumes: Task 1 `PdfCandidate`, `PdfLinkMapper.addAll`.
- Produces: `PdfLinks` (`@Component`): `void add(long workId, List<PdfCandidate> candidates)` — normalises each URL with
  `WebUrls.normalise` (drops non-http(s)), drops duplicates, writes. `static List<PdfCandidate> none()`.
  `HarvestedWork` gets `List<PdfCandidate> pdfCandidates` in Task 3; `WorkRecord.pdfCandidates()` here.

- [ ] **Step 1: Failing tests** — `everyLocationPdfIsACandidate` (two locations, one repository with `cc-by`),
  `landingPageOnlyLocationGivesNone`, `crossrefPdfLinksAreCandidates` (`text-mining` and `similarity-checking` both
  kept, `text/xml` dropped), `harvestWritesCandidates` (IT), `backfillWritesCandidates` (IT).
- [ ] **Step 2:** run them → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** `$TMPDIR/m.sh -pl indexer -am verify -Dtest='OpenAlexWorksTest,CrossrefWorksTest' -Dit.test='OpenAlexHarvestHandlerIT,CrossrefHarvestHandlerIT,BackfillFileIT' -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] **Step 5:** commit `feat(indexer): PDF candidates from OpenAlex locations and Crossref links`.

### Task 3: Candidates from the layers

**Files:**
- Modify: `indexer/.../layer/HarvestedWork.java` (+ `List<PdfCandidate> pdfCandidates`, a constructor keeping the old
  arity with an empty list), `indexer/.../layer/LayerWriter.java` (after the upsert: `pdfLinks.add`),
  `layer/oai/OaiRecordMapper.java` (`dc:identifier` and `dc:relation` values that `isFileLink` and are PDFs or OJS galleys
  `…/article/download/…` → candidates, origin `OAI`; not `URL` identifiers as today),
  `layer/europepmc/*` (`fullTextUrlList.fullTextUrl` with `documentStyle` `pdf` → `EUROPEPMC`, repository true),
  `content/route/EuropePmcProbe.java` (the same list from probe answers, for the work asked about),
  `layer/feed/FeedItems.java`/`FeedLayer.java` (`FeedItem.pdfLinks` → `FEED`; the page read's `PageMeta.pdfUrl` → `PAGE`, any
  licence; `best_oa_url` unchanged), `layer/magtech/*` (page `pdfUrl` → `MAGTECH`), `layer/zenodo/ZenodoRecords.java`
  (record `files` of type `application/pdf` → `ZENODO`, repository true), `layer/datacite/DataCiteRecords.java`
  (`contentUrl` ending `.pdf` or typed PDF → `DATACITE`, repository true). J-STAGE: none (its `_pdf` path is disallowed by robots.txt).
- Test: the mappers' unit tests (`OaiRecordMapperTest`, `ZenodoRecordsTest`, `DataCiteRecordsTest`, `FeedItemsTest`,
  Europe PMC parser test), `FeedLayerIT` (candidates written), `LayerWriter` IT or the closest existing.

- [ ] **Step 1: Failing tests** — `ojsGalleyIsACandidateNotAUrlIdentifier`, `oaiRelationPdfIsACandidate`,
  `europePmcPdfUrlIsARepositoryCandidate`, `feedEnclosureAndPageMetaAreCandidates`, `zenodoPdfFileIsACandidate`,
  `dataCiteContentUrlIsACandidate`, `layerWriterStoresCandidates` (IT).
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** focused classes → PASS, plus every test class of a changed file.
- [ ] **Step 5:** commit `feat(indexer): PDF candidates from OAI, Europe PMC, feeds, pages, Zenodo and DataCite`.

### Task 4: PdfStore, GROBID and the PDF route

**Files:**
- Move: `indexer/.../content/institutional/GrobidPdfClient.java` → `indexer/.../content/pdf/GrobidPdfClient.java` (public; `InstitutionalRoute` imports it)
- Create: `indexer/.../content/pdf/PdfStore.java`, `PdfRoute.java`, `PdfProperties.java`
- Modify: `indexer/.../http/PoliteHttp.java` (an overload `get(URI uri, Map<String,String> headers, long maxBytes)` that
  caps this response below the global cap; same crawl checks), `indexer/src/main/resources/application.yml`, `.env.example`
- Modify: `web/.../api/public_/ProvenanceBuilder.java` (route `PDF` labelled "PDF (GROBID)")
- Test: `indexer/src/test/.../content/pdf/PdfStoreTest.java`, `PdfRouteIT.java` (WireMock for the PDF hosts and GROBID;
  a small CC0 PDF fixture under `src/test/resources/pdf/` and a TEI fixture)

**Interfaces:**
- Consumes: Task 1 mappers; `PoliteHttp.get/tdmReserved`, `CrawlRefused`, `LicencePolicy.isOpen`, `TeiConverter`,
  `OpenAlexTeiRoute.knownWords()`, `ApiUsageMapper.reserve`, `ServiceOutageException`, `BudgetExhaustedException`.
- Produces:
  - `PdfStore(Path blobsDir)`: `String put(byte[] pdf, boolean open)` (sha256; writes `pdf-open|pdf-closed/<sha[0:2]>/<sha>.pdf`,
    not gzipped, temp file + atomic move, no-op when present), `Optional<byte[]> get(String sha, boolean open)`,
    `boolean move(String sha, boolean toOpen)` (moves the PDF and its TEI files; false when the PDF is missing),
    `boolean deleteClosed(String sha)` (the PDF and its TEI files), `void putTei(String sha, boolean open, String grobidVersion, byte[] tei)`
    (`<sha>.<grobidVersion>.tei.xml.gz` next to the PDF, gzipped), `Optional<byte[]> getTei(String sha, boolean open, String grobidVersion)`. A missing file is never an error: the `pdf-closed` folder may have been deleted by hand on the NFS (emergency removal, Markus 2026-12-10; Garrulus has no task for it).
  - `GrobidPdfClient.version() -> String` (`GET /api/version`, read once and cached; GROBID down → the usual retryable
    `HttpProblem`).
  - `PdfRoute implements ContentRoute`, `@Order(5)`, `route() = "PDF"`, `applies(w, s)`: enabled, GROBID URL set,
    and (`hasCandidates(w.id())` or the landing fallback applies — Task 5).
  - `fetch(w, s)`, stored copies first: a work with a `work_pdf` row whose file exists never downloads again; with
    `getTei` of the current GROBID version present it skips GROBID and only runs `TeiConverter`; else GROBID on the
    stored PDF, then `putTei`. Only a work without a usable stored PDF goes to the candidates. `applies` is also true for
    a work with a stored PDF (reprocess, `reprocess:true` included). Then the candidates of `forWork`, skipping those with an outcome tried within 30 days, ranked: open licence
    first, then `repository`, then the rest, `LANDING` last; per candidate: host skipped while `pdfSkipUntil` is in
    the future or `tdmReserved`; daily cap `PDF` (`api_usage`, `BudgetExhaustedException` at 00:05 UTC); `get(uri,
    {Accept: application/pdf,*/*}, maxBytes)`; a body that is not `application/pdf` and does not start `%PDF-` →
    outcome `NOT_PDF` (and `pdfRefused` on 401/403/429 or HTML); `CrawlRefused` ROBOTS/SEARCH_OPT_OUT → outcome named
    after it; after the fetch, `tdmReserved(uri)` true → outcome `TDM_RESERVED`, bytes dropped; else `pdfAccepted`,
    store (`open` = `LicencePolicy.isOpen(candidate licence ?? work licence)`), `work_pdf` row, GROBID → TEI;
    GROBID 500/204/empty → outcome `UNREADABLE`, next candidate; GROBID down → `ServiceOutageException("GROBID",
    now+30min)`; a TEI without a body paragraph → `NO_TEXT`, next; success → outcome `OK`,
    `FetchedContent("PDF", "TEI", teiBytes, doc, licence, url, true)`. Retryable HTTP problems of a candidate host
    (5xx, timeouts, `ROBOTS_UNAVAILABLE`) → outcome `DOWN` without `pdfRefused`, next candidate; when every candidate
    was DOWN, throw `ServiceOutageException("PDF hosts", now+30min)`.
  - Growth limit: with `max-store-bytes` set and `sizes()` total at or above it → `ServiceOutageException("PDF store
    full", now+1d)` and `AdminNoticeMapper.insert("PDF_STORE_FULL", "pdf-store-full:<utc date>", …)`.

- [ ] **Step 1: Failing tests** — `PdfStoreTest`: `writesIntoTheRightTree`, `sameBytesOneFile`, `moveBetweenTrees`.
  `PdfRouteIT`: `fetchesStoresConvertsAndReturnsTei` (open licence → `pdf-open`, `work_pdf` OPEN, FetchedContent fulltext),
  `closedLicenceGoesToTheClosedTree`, `htmlAnswerIsNoPdf`, `reservationOnTheResponseDiscardsThePdf`,
  `reservedHostIsNeverAsked` (WireMock: zero requests), `robotsDisallowSkipsTheCandidate`, `rankingTriesOpenThenRepositoryFirst`,
  `refusalsSkipTheHostAfterFive`, `unreadablePdfKeptAndNextTried`, `grobidDownDefers`, `dailyCapDefersToTomorrow`,
  `tooLargeIsSkipped`, `allHostsDownDefers`, `storeFullDefersAndWritesOneNotice`, `samePdfTwoWorksOneFile`,
  `offWithoutGrobidUrl`, `storedPdfIsNotDownloadedAgain` (WireMock: zero requests to the PDF host),
  `storedTeiSkipsGrobid` (WireMock GROBID: zero `processFulltextDocument` calls), `newGrobidVersionRunsGrobidOnTheStoredPdf`
  (TEI of an older version present → one GROBID call, new TEI file written, old kept),
  `missingStoredPdfFallsBackToCandidates`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dtest=PdfStoreTest -Dit.test=PdfRouteIT -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** implement; `InstitutionalRoute` and its tests still green after the move.
- [ ] **Step 4:** same plus `-Dit.test='PdfRouteIT,InstitutionalRouteIT,ResolveContentHandlerIT'` → PASS.
- [ ] **Step 5:** commit `feat(indexer): the PDF content route (crawl policy, TDM reservations, open and closed stores, GROBID)`.

### Task 5: Landing-page fallback

**Files:**
- Create: `indexer/.../content/pdf/LandingPdf.java`
- Modify: `PdfRoute.java` (`applies` and `fetch` use it when no untried candidate is left)
- Test: `indexer/src/test/.../content/pdf/LandingPdfIT.java`

**Interfaces:**
- Produces: `LandingPdf.applies(Work w) -> boolean`: switch on, `w.doi() != null`, `w.origin()` not `BACKFILL`, no
  `text_lookup` `PDF_LANDING` within 180 days. `LandingPdf.find(Work w) -> Optional<PdfCandidate>`: daily cap
  `PDF_LANDING` (`api_usage`; `BudgetExhaustedException`); `ArticlePages.read(http, URI("https://doi.org/" + doi))`
  (redirects under the crawl policy); the final host TDM-reserved or `search=no` → none; `pdfUrl` → candidate origin
  `LANDING` (written with `PdfLinks.add`); records `text_lookup` `PDF_LANDING` (found or not; outages not recorded,
  they propagate as the route's DOWN).

- [ ] **Step 1: Failing tests** — `landingPageGivesACandidateThatIsFetched`, `backfillWorkGetsNoLanding`,
  `askedOnceIn180Days`, `reservedLandingHostAsksNothingMore`, `noDoiNoLanding`, `landingCapDefers`, `switchOff`.
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** `LandingPdfIT,PdfRouteIT` → PASS.
- [ ] **Step 5:** commit `feat(indexer): landing-page fallback for PDF links of live works`.

### Task 6: Store lifecycle and catching up

**Files:**
- Create: `indexer/.../content/pdf/PdfStoreSyncHandler.java` (`PDF_STORE_SYNC`), `PdfPendingHandler.java` (`PDF_PENDING`), `PdfRegrobidHandler.java` (`PDF_REGROBID`), `PdfScheduler.java`
- Test: `PdfLifecycleIT.java`

Behaviour:
- `PDF_STORE_SYNC {}` (daily, `garrulus.content.pdf.sync-cron` `0 10 6 * * *` UTC, not behind the harvest switch):
  `mismatchedStores` in batches of 1000 → `PdfStore.move` + `setStore`; then the closed PDFs on hosts in
  `tdmReservedHosts()` (`closedOnHosts`) → deleted (file when no other row holds it, and the row).
- Removing all closed PDFs is not a Garrulus task: the `pdf-closed` folder is deleted by hand on the NFS (emergency only).
  Afterwards the rows stay (the works keep their names and are not fetched again); a sync that finds a file missing
  leaves its row unchanged and logs one INFO line per run with the count.
- `PDF_REGROBID {"afterId":0,"batch":200}` (admin only, never scheduled): for stored PDFs (`work_pdf` by work id) whose
  TEI of the current GROBID version is missing, runs GROBID, `putTei`, and enqueues `FIND_NAMES {"workId","force":true}`
  at REPROCESS when the converted document differs; continues per batch at REPROCESS; GROBID down defers 30 minutes
  without an attempt; a missing PDF is skipped.
- `PDF_PENDING {"afterId":0,"limit":1000}` (admin): `RESOLVE_CONTENT {"workId":n}` at REPROCESS for works from
  `workIdsWithUntriedCandidates` (key `resolve:pdf:<id>`), continues per batch while full.

- [ ] **Step 1: Failing tests** — `licenceChangeMovesTheFile` (both directions), `reservedHostsClosedPdfsAreDeleted`
  (an open PDF on that host stays), `sharedFileKeptWhileAnotherRowHoldsIt`, `missingClosedFileIsSkipped` (folder deleted, the sync runs without error, rows unchanged),
  `pendingEnqueuesResolveForUntriedCandidates`, `regrobidWritesNewTeiAndReindexesChangedDocuments`,
  `regrobidSkipsWorksWithCurrentTei`, `licenceChangeMovesTheTeiWithThePdf`.
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** PASS.
- [ ] **Step 5:** commit `feat(indexer): PDF store sync, catch-up and GROBID re-run tasks`.

### Task 7: Admin status and docs

**Files:**
- Modify: `web/.../api/AdminStatusController.java` (`pdf`: per store files and bytes, bytes added in 30 days, today's
  `PDF` and `PDF_LANDING` usage, top 20 hosts by candidate outcome over 30 days: tried, `OK`, refused), `frontend/src/pages/admin/AdminStatusPage.tsx`
  ("PDF store" section), `CLAUDE.md` (configuration lines, the route in the content order, the tasks, GROBID on the VM),
  `docs/adr/0013-*.md` (amendment: candidates from every route, landing fallback, store trees), `docs/archive/dev-checks/m6d-dev-check.md`
  (phase 3 local run and the VM steps for Markus: GROBID CRF image bound to 127.0.0.1, `GARRULUS_GROBID_URL`, then
  `PDF_PENDING`), the spec's status line ("Phase 3 built")
- Test: `AdminStatusControllerIT` (`pdf` section), `AdminStatusPage.test.tsx`

- [ ] **Step 1: Failing tests** — `statusReportsPdfStore`, frontend `showsPdfStore`.
- [ ] **Step 2:** run → FAIL. **Step 3:** implement and write the docs.
- [ ] **Step 4:** full build: `$TMPDIR/m.sh verify` and `cd frontend && npm test && npm run build` → green.
- [ ] **Step 5:** commit `feat: PDF store on the admin Status page; docs for the PDF route`.
