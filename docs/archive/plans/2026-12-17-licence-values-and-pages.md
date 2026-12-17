# Licence values and licence pages Implementation Plan

Status: built 2026-12-17 (all 12 tasks; spec in `docs/archive/specs`).

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep every raw licence value per work, manage licence pages in the admin UI instead of `licence-pages.tsv`,
check mapped pages monthly by the hash of their extracted policy text, and re-evaluate affected works when a value's
interpretation changes.

**Architecture:** Store module gets migration V34 and mappers for `licence_value`, `work_licence`, `licence_page`,
`licence_page_event`, `licence_page_read`. The indexer's `LicencePolicy` reads pages from a DB snapshot, layers hand
their raw values to `WorksPager.store`, and five task handlers (`LICENCE_REINTERPRET`, `LICENCE_APPLY`,
`LICENCE_PAGE_READ`, `LICENCE_PAGE_CHECK`, `LICENCE_BACKFILL`) do the work. `web` gets admin endpoints, the frontend a
Licence pages section on the Status page's Licences tab.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway, Postgres 19, jsoup, React + Mantine + react-query, Vitest.

**Spec:** `docs/archive/specs/2026-12-17-licence-values-and-pages-design.md`

## Global Constraints

- Migration is `V34__licence_values_and_pages.sql`; never edit an older one. The search cleanup planned as V34 becomes
  V35 (`docs/search.md`, `CLAUDE.md`).
- Raw values are stored as `LicenceMisses` stores them: trimmed, whitespace collapsed, at most 300 characters.
- Codes a page may map to: `cc-by`, `cc-by-sa`, `cc-by-nc`, `cc-by-nd`, `cc-by-nc-sa`, `cc-by-nc-nd`, `cc0`,
  `public-domain`, `ogl`, `boai` (`LicencePolicy.isCode`).
- Page keys as `LicencePolicy.pageKey`: no scheme, query or fragment, lower case, no trailing slash.
- Task priorities: `LICENCE_PAGE_READ` LIVE; `LICENCE_REINTERPRET`, `LICENCE_APPLY` REPROCESS; `LICENCE_PAGE_CHECK`,
  `LICENCE_BACKFILL` BACKGROUND. Every handler idempotent (at-least-once delivery).
- Cron property `garrulus.licences.page-check-cron` (env `GARRULUS_LICENCES_PAGE_CHECK_CRON`), default
  `0 0 4 1 * *`; unreachable pages suspend after 60 days.
- Notice kinds `LICENCE_PAGE_CHANGED` (dedup `licence-page-changed:<page>:<hash12>`) and `LICENCE_PAGE_UNREACHABLE`
  (dedup `licence-page-unreachable:<page>:<date>`).
- Admin endpoints are under `/api/admin/licence-pages`, need `AdminAccess.check`, and stay out of `openapi.yaml`.
- `web` never fetches outside pages; reads go through the indexer task queue.
- Docs change in the same task as the behaviour (`docs/content.md`, `docs/running.md`, `docs/merge-ranks.md`, README
  "Configuration" and "Protocols", `frontend/src/pages/ProtocolsPage.tsx`).
- No commits unless Markus asks (memory: commit on main when asked). Build: `mvn -B -o -pl <module> -am verify
  -Dit.test=<IT>` (the sandbox cannot write `~/.m2`, so `-o` and `-am`).

## Review Focus

- A value whose interpretation does not change must not touch any work: a reinterpretation after a deploy with no parser
  change enqueues no `LICENCE_APPLY` (test in Task 5).
- A work harvested before this feature (no `work_licence` rows, or only some layers) keeps its `work.license` when a
  value of another work changes, and keeps its access layer's licence when a different layer's value changes (Task 4).
- A blob shared by two works (same PDF, same TEI) is not deleted while another retained content row references it
  (Task 4).
- A page whose site answers 403/404 or refuses by robots.txt is `UNREACHABLE`, not `CHANGED`, and is not suspended
  before 60 days (Task 8).
- The same deposited page under `http`, `https`, a fragment and a trailing slash maps once (one `licence_page` row),
  and a read of `…#openAccessPolicy` extracts the same text as the admin saw (Tasks 2, 6).

---

### Task 1: Schema V34 and store mappers

**Files:**
- Create: `store/src/main/resources/db/migration/V34__licence_values_and_pages.sql`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/licence/{LicenceValue,WorkLicence,LicencePage,LicencePageEvent,LicencePageRead}.java` (records)
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/licence/{LicenceValueMapper,WorkLicenceMapper,LicencePageMapper,LicencePageReadMapper}.java` and their XML under `store/src/main/resources/org/catalogueoflife/garrulus/store/licence/`
- Modify: `docs/search.md`, `CLAUDE.md` (V34 → V35 for the search cleanup)
- Test: `store/src/test/java/org/catalogueoflife/garrulus/store/licence/LicenceStoreIT.java`

**Interfaces:**
- Produces:
  - `record LicenceValue(int id, String value, @Nullable String code, @Nullable String pageKey, @Nullable Instant interpretedAt)`
  - `LicenceValueMapper`: `int idFor(String value)` (insert if missing, returns id), `List<LicenceValue> all()`,
    `List<LicenceValue> byPage(String pageKey)`, `int setCode(int id, @Nullable String code, @Nullable String pageKey, Instant at)`
  - `record WorkLicence(long workId, String layer, short ord, int valueId, String value, Instant seen)`
  - `WorkLicenceMapper`: `List<WorkLicence> forWork(long workId)`, `int replace(long workId, String layer, List<Integer> valueIds, Instant seen)`
    (deletes and inserts only when the ordered list differs; returns rows written), `List<Long> worksWithValue(int valueId, long afterWorkId, int limit)`,
    `int moveWork(long fromWork, long toWork)` (rows of layers the target lacks; the rest deleted)
  - `record LicencePage(String pageKey, String code, String state, String readUrl, @Nullable String selector, String policyText, @Nullable String policyHash, @Nullable String note, @Nullable String confirmedBy, @Nullable Instant confirmedAt, Instant created, @Nullable Instant lastCheckAt, @Nullable String lastCheckOutcome, @Nullable String lastCheckText, @Nullable String lastCheckHash, @Nullable Instant unreachableSince, @Nullable Instant suspendedAt)`
  - `LicencePageMapper`: `List<LicencePage> all()`, `@Nullable LicencePage get(String pageKey)`, `int upsert(LicencePage p)`,
    `int delete(String pageKey)`, `int recordCheck(String pageKey, Instant at, String outcome, @Nullable String text, @Nullable String hash, @Nullable Instant unreachableSince)`,
    `int suspend(String pageKey, Instant at)`, `int confirm(String pageKey, String text, String hash, String by, Instant at)`,
    `int addEvent(LicencePageEvent e)`, `List<LicencePageEvent> events(String pageKey)`
  - `record LicencePageEvent(@Nullable Long id, String pageKey, Instant at, String actor, String action, @Nullable String oldCode, @Nullable String newCode, @Nullable String policyHash, @Nullable String note)`
  - `record LicencePageRead(long id, String url, @Nullable String selector, String state, @Nullable String reason, @Nullable String finalUrl, @Nullable String policyText, @Nullable String policyHash, @Nullable String requestedBy, Instant created, @Nullable Instant finished)`
  - `LicencePageReadMapper`: `long create(String url, @Nullable String selector, @Nullable String by)`, `@Nullable LicencePageRead get(long id)`,
    `int start(long id)`, `int finish(long id, String state, @Nullable String reason, @Nullable String finalUrl, @Nullable String text, @Nullable String hash, Instant at)`,
    `int purgeBefore(Instant before)`

- [ ] **Step 1: Write `LicenceStoreIT`** (Testcontainers, as the other store ITs): `idFor` returns the same id twice;
  `replace` writes 2 rows then 0 for the same list and 1+delete for a changed list; `worksWithValue` pages by work id;
  after migration `licencePages.get("resar.elpub.ru/jour/about/editorialpolicies").code()` is `cc-by`,
  `get("atr.vsu.edu.ph/open-access").readUrl()` is `https://atr.vsu.edu.ph/index.php/ATR/open-access`, 18 pages in
  `all()` all with `policyHash` null and state `ACTIVE`, one `CREATED` event each with actor `licence-pages.tsv`;
  `admin_notice` accepts kind `LICENCE_PAGE_CHANGED`.
- [ ] **Step 2: Run it**: `mvn -B -o -pl store -am verify -Dit.test=LicenceStoreIT` → FAIL (no migration).
- [ ] **Step 3: Write V34** per the spec's "Data" section: the five tables (CHECK lists as in the spec, index
  `work_licence (value_id)`, index `licence_value (page_key)`), the 18 TSV rows (11 from 2026-12-08, ATR and the six
  2026-12-17 `boai` pages from the current `licence-pages.tsv`) with their events, the `DELETE FROM licence_unmapped`
  of those page keys (V11's expression), and the `admin_notice_kind_check` with the two new kinds added to V33's list.
- [ ] **Step 4: Write records, mappers and XML.** `replace` compares in SQL or Java; `moveWork` mirrors
  `work_sighting`'s move.
- [ ] **Step 5: Run** the IT → PASS; renumber V34 → V35 in `docs/search.md` and `CLAUDE.md`.

### Task 2: `LicencePolicy` interpretation and the page snapshot

**Files:**
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/content/LicencePolicy.java`
- Delete: `indexer/src/main/resources/licence-pages.tsv`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/LicencePages.java`
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/content/LicencePolicyTest.java`,
  `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/licence/LicencePagesIT.java`

**Interfaces:**
- Consumes: `LicencePageMapper.all()` (Task 1).
- Produces:
  - `record PageState(String code, boolean suspended)`; `static void LicencePolicy.setPages(Map<String, PageState> pages)` (snapshot, volatile)
  - `static @Nullable String LicencePolicy.urlCode(@Nullable String url)`: unchanged contract; a SUSPENDED page gives null
  - `static boolean LicencePolicy.suspendedPage(@Nullable String url)`
  - `static @Nullable String LicencePolicy.interpret(@Nullable String value)`: URL (`http…`) → `urlCode`; else `normalise` if `isCode`, else null
  - `static @Nullable String LicencePolicy.layerLicence(Layer layer, List<String> values)`: first value whose `interpret` is non-null;
    for `Layer.OPENALEX` `normalise` of the first value (codes or not, as `OpenAlexWorks` does now)
  - `static String LicencePolicy.pageKey(String url)` becomes public
  - `LicencePages` (`@Component`): `void reload()`, scheduled every 60 s (`fixedDelay`), and at start

- [ ] **Step 1: Tests.** Move `checkedPolicyPagesMapToTheirCode` to a snapshot set in `@BeforeEach`
  (`setPages(Map.of("resar.elpub.ru/jour/about/editorialpolicies", new PageState("cc-by", false), "kamniro.elpub.ru/jour/about/editorialpolicies", new PageState("boai", true)))`):
  `urlCode("https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy")` = `cc-by`, `urlCode("http://RESAR.elpub.ru/jour/about/editorialPolicies/")` = `cc-by`,
  `urlCode(kamniro…)` null and `suspendedPage(kamniro…)` true; `interpret("CC BY 4.0")` = `cc-by`,
  `interpret("https://spdx.org/licenses/CC-BY-4.0.html")` = `cc-by`, `interpret("other-oa")` null,
  `interpret("https://www.elsevier.com/tdm/userlicense/1.0/")` null;
  `layerLicence(CROSSREF, List.of("https://www.elsevier.com/tdm/userlicense/1.0/", "http://creativecommons.org/licenses/by/4.0/"))` = `cc-by`;
  `layerLicence(OPENALEX, List.of("publisher-specific-oa"))` = `publisher-specific-oa`. Drop `policyPagesNeedAKnownCode`
  (the TSV parser goes). `LicencePagesIT`: after `reload()`, `urlCode` of a migrated page is its code; a row set
  SUSPENDED gives null.
- [ ] **Step 2: Run** `-Dtest=LicencePolicyTest` → FAIL.
- [ ] **Step 3: Implement**; remove `PAGES`, `loadPages`, `parsePages` and the TSV.
- [ ] **Step 4: Run** `LicencePolicyTest` and `LicencePagesIT` → PASS. Run the layer tests (`CrossrefWorksTest`,
  `OaiRecordMapperTest`, `FeedItemsTest`, `ZenodoRecordsTest`, `DataCiteRecordsTest`) → still PASS.

### Task 3: Layers hand over raw values; `WorksPager` stores them

**Files:**
- Modify: `indexer/.../openalex/WorkRecord.java` (add `List<String> licenceValues`, last component), `indexer/.../openalex/OpenAlexWorks.java`,
  `indexer/.../crossref/CrossrefWorks.java`, `indexer/.../layer/oai/OaiRecordMapper.java`, `indexer/.../layer/feed/FeedItems.java`,
  `indexer/.../layer/zenodo/ZenodoRecords.java`, `indexer/.../layer/datacite/DataCiteRecords.java`,
  `indexer/.../layer/HarvestedWork.java` (add `List<String> licenceValues`, defaulting to empty in the existing constructors),
  `indexer/.../layer/LayerWriter.java`, `indexer/.../harvest/WorksPager.java` (last `store` overload takes `List<String> licenceValues`),
  the merge handler (`MergeWorksHandler`: `workLicences.moveWork`), `docs/merge-ranks.md`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/LicenceValues.java`
- Test: each layer's existing test class; `indexer/src/test/java/.../harvest/WorksPagerIT.java` (or the IT that covers `store`)

**Interfaces:**
- Consumes: `LicencePolicy.layerLicence` (Task 2), `LicenceValueMapper.idFor`, `WorkLicenceMapper.replace`/`moveWork` (Task 1).
- Produces: `LicenceValues` (`@Component`): `static String clean(String raw)` (trim, collapse whitespace, cut at 300;
  the same rule `LicenceMisses` uses, which then calls it), `void record(long workId, Layer layer, List<String> values, Instant seen)`
  (cleaned, blanks and duplicates dropped, order kept; an empty list records nothing).

- [ ] **Step 1: Tests.** Per layer, the parsed record exposes the raw values in record order and its licence equals
  `layerLicence(layer, values)`; e.g. `CrossrefWorksTest`: a record with an Elsevier TDM URL and a CC BY URL gives
  `licenceValues` of both URLs and licence `cc-by`. `WorksPagerIT`: storing a Crossref record writes 2 `work_licence`
  rows (ord 0, 1); storing it again writes none; a merge moves them.
- [ ] **Step 2: Run** the layer tests → FAIL.
- [ ] **Step 3: Implement.** Each parser collects every licence value it reads (Crossref `license[].URL`; OpenAlex the
  location licence it uses; OAI `dc:rights` values and license hrefs; feed licence elements; Zenodo `rights[].id` and
  URLs; DataCite `rightsUri` and `rightsIdentifier`) and sets the licence through `layerLicence`. A layer form that
  `interpret` misses (OAI OGL wording, feed CC words) moves into `interpret`; the existing tests pin the codes.
  `WorksPager.store` calls `licenceValues.record(r.id(), layer, values, now)` in its transaction. Europe PMC, J-STAGE,
  MAGTECH, HTML and BLR give none. `docs/merge-ranks.md`: the work's licence is also kept as raw values per layer
  (`work_licence`) and recomputed from them (Task 4).
- [ ] **Step 4: Run** the layer tests, `WorksPagerIT`, `MergeRanksDocTest` → PASS.

### Task 4: Recompute and `LICENCE_APPLY`

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/{WorkLicences,LicenceApplyHandler}.java`
- Modify: `store/.../blob/BlobStore.java` (+ implementations), `store/.../content/ContentMapper` (+XML), `store/.../work/WorkMapper` (+XML),
  the PDF mappers (`WorkPdfLinkMapper`, `WorkPdfMapper` + XML), `indexer/.../content/pdf/PdfRoute.java` (make `governing` a public static on `LicencePolicy` or a shared helper)
- Test: `indexer/src/test/java/.../licence/WorkLicencesTest.java`, `indexer/src/test/java/.../licence/LicenceApplyHandlerIT.java`

**Interfaces:**
- Consumes: Tasks 1–3.
- Produces:
  - `WorkLicences.recompute(List<WorkLicence> rows, @Nullable String currentLicence, @Nullable String accessLayer) -> @Nullable String` (pure):
    per layer `layerLicence`; best `Layer.accessRank`, latest `seen` on ties; `accessLayer` without rows contributes `currentLicence`.
  - `LicenceApplyHandler` type `LICENCE_APPLY`, payload `{"workIds":[…],"withhold":bool}`.
  - `BlobStore.delete(String sha256)`; `ContentMapper.retainedRefs(String sha256) -> int`; `ContentMapper.setRetention(long id, @Nullable String license, boolean retained)`;
    `WorkMapper.setLicense(long workId, @Nullable String license)`; `WorkPdfLinkMapper/WorkPdfMapper.relicense(long workId, String origin, @Nullable String from, @Nullable String to)`.
  - `static @Nullable String LicencePolicy.governing(LicencePolicy p, @Nullable String fetch, @Nullable String work)` (moved from `PdfRoute`).

- [ ] **Step 1: `WorkLicencesTest`**: OpenAlex `cc-by` and Crossref `cc-by-nc` → `cc-by` (rank 0 wins); Crossref only
  with a page value whose snapshot is SUSPENDED → null; no rows, `currentLicence` `cc-by`, `accessLayer` OAI → `cc-by`;
  Crossref rows giving null, `accessLayer` OAI (no rows), `currentLicence` `cc-by-sa` → `cc-by-sa`; two OAI-rank layers
  (OAI, MAGTECH) → the later `seen` wins.
- [ ] **Step 2: `LicenceApplyHandlerIT`**: (a) a work with a retained `OPENALEX_TEI` row under `boai`, page suspended,
  `withhold:true` → `work.license` null, row `retained=false`, blobs still exist; then page ACTIVE, apply again → row
  `retained=true`, no `RESOLVE_CONTENT` queued. (b) same with `withhold:false` → blobs deleted. (c) a blob shared with a
  second work's retained row → not deleted. (d) a closed work becoming open with no blobs → `RESOLVE_CONTENT
  {"workId":n,"freeOnly":true}` at REPROCESS. (e) a work with a `work_pdf` row → one `PDF_STORE_SYNC` queued (dedup per
  day). (f) `work_pdf_link` of origin CROSSREF with licence `boai` → null when Crossref's licence went null. (g) a work
  whose recomputed licence equals `work.license` → nothing written.
- [ ] **Step 3: Run** both → FAIL. **Step 4: Implement.** Content routes governed by the work's licence:
  `OPENALEX_TEI`, `ABSTRACT`, `GROBID_LOCAL` (through `governing` with the `work_pdf` licence). Other routes keep
  their own licence. **Step 5: Run** → PASS; run `PdfRouteTest`/IT and `ResolveContentHandler` tests → PASS.

### Task 5: `LICENCE_REINTERPRET` and its triggers

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/LicenceReinterpretHandler.java`
- Modify: an indexer start hook (an `ApplicationReadyEvent` listener in the same package) enqueueing `{}` with key
  `licence-reinterpret:<build version>` (`BuildProperties`, else the jar's implementation version)
- Test: `indexer/src/test/java/.../licence/LicenceReinterpretHandlerIT.java`

**Interfaces:**
- Consumes: `LicenceValueMapper`, `WorkLicenceMapper.worksWithValue`, `LicencePages.reload()`, `LicencePolicy.interpret`/`suspendedPage`.
- Produces: type `LICENCE_REINTERPRET`, payload `{"page":"<key>"}` or `{}`; batches of 500 work ids per `LICENCE_APPLY`.
  Values whose `page_key` is null but whose URL's page key now has a row get `page_key` set.

- [ ] **Step 1: IT**: values stored with codes matching `interpret` → `{}` enqueues no `LICENCE_APPLY` (Review Focus 1);
  a value of a page switched to SUSPENDED → `{"page":…}` sets its code null and enqueues `LICENCE_APPLY` with
  `withhold:true` for its 2 works; the page recoded `boai` → `cc-by` → `withhold:false`; `pageKey` filled for a
  value of a newly created page.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement** (reload the snapshot first). **Step 4: Run** → PASS.
- [ ] **Step 5: Docs**: `docs/running.md` task list (`LICENCE_REINTERPRET`, `LICENCE_APPLY`); `docs/content.md` "Unmapped
  licences" paragraph: values per work, re-evaluation, withhold versus remove.

### Task 6: `PolicyExtractor`

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/PolicyExtractor.java`
- Create: `indexer/src/test/resources/licence-pages/{elpub-div.html,elpub-h3.html,ojs-page.html}` (trimmed copies of
  kamniro.elpub.ru, www.actbio-vsuet.ru and atr.vsu.edu.ph pages read 2026-12-17: navigation, the policy section, one
  more section, a footer)
- Test: `indexer/src/test/java/.../licence/PolicyExtractorTest.java`

**Interfaces:**
- Produces: `record Extract(String text, String hash)`; `static @Nullable Extract PolicyExtractor.extract(String html, String url, @Nullable String selector)`;
  `static String PolicyExtractor.normalise(String text)` (NFC, whitespace collapsed, trimmed); hash = `BlobStore.sha256(text)`.

- [ ] **Step 1: Tests**: `elpub-div.html` with `…#openAccessPolicy` → text starts "Политика свободного доступа Этот
  журнал" and does not contain "Архивация"; `elpub-h3.html` with the same fragment (absent there) → the `<h3>`
  "Политика свободного доступа" section, without "Архивация"; `ojs-page.html` without fragment → starts "Open Access The
  Annals of Tropical Research" and contains no "Citations"; a changed footer or navigation gives the same hash; a
  changed word in the policy gives another; selector `#nothing` → null; a page with none of the rules → null.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement** the five rules of the spec's "Policy extraction". **Step 4: Run** → PASS.

### Task 7: `LICENCE_PAGE_READ`

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/LicencePageReadHandler.java`
- Test: `indexer/src/test/java/.../licence/LicencePageReadHandlerIT.java` (the HTTP stub the lookup ITs use)

**Interfaces:**
- Consumes: `LicencePageReadMapper` (Task 1), `PoliteHttp.get(URI, Map)` (crawl policy applies), `PolicyExtractor.extract` (Task 6).
- Produces: type `LICENCE_PAGE_READ`, payload `{"readId":n}`; finishes the read `DONE` (final URL, text, hash) or `FAILED`
  (reason: `HTTP <status>`, `crawl refused`, `no policy found`, `not HTML`); purges reads older than 30 days on each run.

- [ ] **Step 1: IT**: a stubbed page → DONE with the extract; 404 → FAILED `HTTP 404`; robots disallow → FAILED
  `crawl refused`; a page without a policy → FAILED `no policy found`.
- [ ] **Step 2–4:** run → FAIL, implement, run → PASS.

### Task 8: `LICENCE_PAGE_CHECK`, cron and notices

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/{LicencePageCheckHandler,LicencePageCheckScheduler}.java`
- Modify: `indexer/src/main/resources/application.yml` (`garrulus.licences.page-check-cron`), README "Configuration"
  and "Protocols", `frontend/src/pages/ProtocolsPage.tsx`, `docs/content.md`, `docs/running.md`
- Test: `indexer/src/test/java/.../licence/LicencePageCheckHandlerIT.java`

**Interfaces:**
- Consumes: Tasks 1, 6, `AdminNoticeMapper.insert`, `TaskQueue.enqueue`.
- Produces: type `LICENCE_PAGE_CHECK`, payload `{}`, dedup `licence-page-check:<yyyy-MM>`; events `BASELINE`,
  `SUSPENDED` with actor `check`.

- [ ] **Step 1: IT** (fixed `Clock`): hash null → `BASELINE`, hash stored, state ACTIVE; same text → `SAME`; changed
  text → SUSPENDED, `LICENCE_PAGE_CHANGED` notice, `LICENCE_REINTERPRET {"page"}` queued; no policy → `NO_POLICY` and
  suspended; 404 on first check → `UNREACHABLE`, ACTIVE, `unreachable_since` set; 404 again 61 days later → SUSPENDED
  and `LICENCE_PAGE_UNREACHABLE`; success after an unreachable check clears `unreachable_since`; a SUSPENDED page whose
  text returns to the baseline stays SUSPENDED (outcome `SAME`).
- [ ] **Step 2–4:** run → FAIL, implement, run → PASS. **Step 5:** `ConfigurationDocTest`, `ProtocolsDocTest` → PASS.

### Task 9: Admin endpoints in `web`

**Files:**
- Create: `web/src/main/java/org/catalogueoflife/garrulus/web/api/AdminLicencePagesController.java`
- Test: `web/src/test/java/org/catalogueoflife/garrulus/web/api/AdminLicencePagesControllerIT.java`

**Interfaces:**
- Consumes: Task 1 mappers, `LicenceUnmappedMapper`, `TaskQueue`, `AdminAccess`/`AdminOrcids` (actor: the admin
  session's ORCID, else `token`).
- Produces (JSON field names = record components): `GET /api/admin/licence-pages` → `List<LicencePage>`;
  `GET /api/admin/licence-pages/events?page=` → `List<LicencePageEvent>`; `POST /api/admin/licence-pages/reads`
  `{url, selector}` → 202 `{id}` (enqueues `LICENCE_PAGE_READ` LIVE, key `licence-page-read:<id>`; 400 for a
  non-http(s) URL or a selector jsoup cannot parse); `GET /api/admin/licence-pages/reads/{id}` → `LicencePageRead`;
  `PUT /api/admin/licence-pages` `{page, code, readId, note}` (400 unless `isCode(code)` and the read is DONE; page key
  from the read's URL when `page` is blank; event `CREATED` or `RECODED`; state ACTIVE; baseline = the read's
  text/hash; `readUrl` = the read's URL, `selector` the read's); `POST /api/admin/licence-pages/confirm` `{page}` (409
  without a last check text; baseline = last check text/hash, ACTIVE, event `CONFIRMED`); `DELETE
  /api/admin/licence-pages?page=` (event `REMOVED`). Each change enqueues `LICENCE_REINTERPRET {"page"}` (REPROCESS,
  key `licence-reinterpret:<page>:<epoch minute>`) and deletes `licence_unmapped` rows of that page key.

- [ ] **Step 1: IT**: 401 without token; read → 202 and a QUEUED task; PUT with a QUEUED read → 400; PUT with a DONE
  read → row, event, task, unmapped rows gone; PUT with code `mit` → 400; confirm without check → 409; DELETE → event
  `REMOVED`, row gone, task queued. `OpenApiCoverageTest` → PASS (admin paths excluded).
- [ ] **Step 2–4:** run → FAIL, implement, run → PASS.

### Task 10: Status page: Licence pages

**Files:**
- Modify: `frontend/src/api.ts` (types `LicencePage`, `LicencePageEvent`, `LicencePageRead`; functions
  `listLicencePages`, `licencePageEvents`, `readLicencePage`, `getLicencePageRead`, `saveLicencePage`,
  `confirmLicencePage`, `removeLicencePage`), `frontend/src/pages/admin/AdminStatusPage.tsx` (section above "Unmapped
  licences"; a "Map" action on unmapped values that look like URLs)
- Create: `frontend/src/pages/admin/LicencePagesSection.tsx`, `frontend/src/pages/admin/LicencePageDialog.tsx`
- Test: `frontend/src/pages/admin/LicencePagesSection.test.tsx`

**Interfaces:**
- Consumes: Task 9 endpoints.
- Produces: the table of the spec's sketch (page, code, state, confirmed date and actor, last check date and outcome;
  SUSPENDED and UNREACHABLE marked with the brand red), "Map a page" and per-row Review / Edit / History / Remove.
  The dialog polls the read every 1000 ms up to 3 min (as `AdminLookupPage`), shows final URL, page key and text,
  then a code select (the codes of Global Constraints) and a note. Review shows confirmed and new text with words
  added and removed marked (a word diff in the component; no new dependency).

- [ ] **Step 1: Tests**: rows render with state; "Map" on an unmapped URL opens the dialog with the URL filled; Save is
  disabled until the read is DONE; Confirm calls `confirmLicencePage(page)`; the word diff marks a changed word.
- [ ] **Step 2–4:** `cd frontend && npm test -- LicencePagesSection` → FAIL, implement, → PASS; `npm run build` passes.

### Task 11: `LICENCE_BACKFILL`

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/licence/LicenceBackfillHandler.java`
- Modify: `indexer/.../crossref/CrossrefClient.java` (`licences(List<String> dois) -> Map<String, List<String>>`,
  `/works?filter=doi:…&select=DOI,license&rows=<n>`, batching as `DoiBatching`), `docs/running.md`, `CLAUDE.md`
  (backfill waits for go-ahead)
- Test: `indexer/src/test/java/.../licence/LicenceBackfillHandlerIT.java`

**Interfaces:**
- Consumes: `LicenceValues.record`, `WorkLicences.recompute`, `LicenceApplyHandler` payload.
- Produces: type `LICENCE_BACKFILL`, payload `{"afterId":0,"batch":100}`, admin only, BACKGROUND, next batch key
  `licence-backfill:<afterId>`; works without DOI skipped; `LICENCE_APPLY` for works whose recomputed licence differs.

- [ ] **Step 1: IT** (stubbed Crossref): 3 works with DOIs, one without → `work_licence` rows for 3, one apply for the
  work whose page code differs, next batch queued with the last id; an empty batch queues nothing.
- [ ] **Step 2–4:** run → FAIL, implement, run → PASS.

### Task 12: Full verification

- [ ] `mvn -B -o verify` → BUILD SUCCESS; `cd frontend && npm test && npm run build` → pass.
- [ ] Move spec and plan to `docs/archive/specs` and `docs/archive/plans` with a Status line; tell Markus the deploy
  order (indexer first: V34) and the go-ahead steps (`LICENCE_BACKFILL`).
