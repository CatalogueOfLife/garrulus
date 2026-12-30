# Content

Abstract top-ups, Europe PMC and PMC, the institutional route and licences. The PDF route is pdf-route.md.

## Abstract top-up

- Abstract top-up (M6c, `content/topup`, ADR-0010): after the full-text routes, for a work still without an abstract,
  Europe PMC (keyless; `GARRULUS_TOPUP_EUROPEPMC_ENABLED`, `garrulus.content.topup.europepmc.enabled`, default
  true), Springer Nature Meta (`SPRINGER_API_KEY`, free, blank = off; `GARRULUS_TOPUP_SPRINGER_DAILY_CAP`
  100, `api_usage` `SPRINGER_META`), SciELO (`GARRULUS_TOPUP_SCIELO_COLLECTIONS`, `<doi prefix>=<collection>`,
  default `10.1590/=scl`; the PID is the Crossref `alternative-id` of the DOI, asked together with up to 99 SciELO DOIs of the next
  `RESOLVE_CONTENT` tasks and kept a day in memory (`ScieloPids`); the article must carry the same DOI; also asked for parallels and the declared language), CiNii Research (`CINII_APPID`, free,
  blank = off; only abstracts flagged `allow`). Each service at most once in 180 days per work (`text_lookup`; outages
  and spent caps are not remembered; a NO_TEXT work that met either gets the delayed recheck, and after an outage the
  whole run is repeated, see below). Base URLs
  `garrulus.content.topup.{springer,scielo,cinii}.base-url`. OAI JATS (`OAI_JATS`) is the first full-text route
  for journals with a `jats` OAI route; it asks nothing with `GARRULUS_LAYERS_OAI_ENABLED=false` or for a CEASED
  journal. A TEI newly reported by OpenAlex re-resolves a
  work (`RESOLVE_CONTENT {"tei":true}`, REPROCESS) at most `GARRULUS_CONTENT_TEI_RECHECK_PER_DAY` (200) a day.

- **CiNii and the history** (since 2026-12-30): `RESOLVE_CONTENT` does not ask CiNii about a work of origin `BACKFILL`. It
  answers one request at a time, about one in 1.5 s, and had an abstract for 0.5% of the works, while waiting for it took
  over a third of the content tasks' time. The work is stored and named from what there is, and `TOP_UP_ABSTRACT`
  (`{"workId":n}`, key `topup:<id>`, same priority and `run_after`) asks CiNii afterwards, stores an abstract it has and
  queues `FIND_NAMES`. CiNii down: the tasks wait. New works ask it in `RESOLVE_CONTENT` as before. `TOP_UP_ABSTRACT=2` in
  `GARRULUS_INDEXER_TYPE_LIMITS` keeps its queue from taking the workers; **a server that sets the limits itself must list
  it**. A service opts in with `AbstractTopUp.later`.

## Repeats after an outage

- A work of any origin that ends without full text while a full-text route or a top-up service was down is resolved again
  6 hours, then a day, then 3 days later (`RESOLVE_CONTENT` with `"retry":k`, same priority, key `content:<id>:retry:<k>`;
  each repeat only when the run before met an outage again). Without it a backfill work kept its lower text level for
  good: the 7, 30 and 90 day re-checks are only for new works of followed journals. The same repeat, at the host's turn,
  serves a busy PDF host (pdf-route.md): `"retry"` counts all repeats of a work, `"busy"` those for a busy host, which use
  up none of the three after an outage; a run that met both counts as an outage while one is left. No repeat for a spent daily cap (Springer's 100 a day would repeat most of the
  backfill), nor when only the hosts of a work's PDFs were down (`PDF_PENDING` asks them a day later). A work of the history never
  waits for its PDF here: pdf-route.md, "The history: downloading and reading apart".

## Europe PMC and PMC

- Europe PMC by DOI (`EuropePmcProbe`, ADR-0012): the Europe PMC route, the PMC route and the Europe PMC abstract top-up
  read one answer per DOI from `europepmc_probe` (V12). A DOI without a fresh answer is asked together with up to 49
  DOIs of the next due `RESOLVE_CONTENT` tasks, among the first `garrulus.indexer.spread-scan` + 1,000 of the queue
  (`DOI:"a" OR DOI:"b"`, `resultType=core`, one batch at a time, at most
  3,000 characters of DOIs; being quoted, old DOIs with brackets, semicolons or angle signs go along too), so
  www.ebi.ac.uk gets about one search per 50 works at its 200 ms spacing. Answers are kept
  `GARRULUS_CONTENT_EUROPEPMC_PROBE_TTL` (3d, below the 7-day re-check) and purged daily at 05:40 UTC; a miss only
  when its page was complete; Europe PMC's abstract only for a work that had none. A work without a DOI is searched
  by PMCID, and the top-up asks by PMID only when the DOI's answer has no abstract.
- PMC bucket first (ADR-0012 amendment, 2026-12-11): the `PMC` route (`pmc-oa-opendata` on S3, spaced 25 ms, three
  requests an article) runs before `EUROPEPMC`, so Europe PMC's `fullTextXML` is fetched only for what the bucket
  lacks. It takes any PMCID (`PmcidResolver.anyPmcid`: the work's, else the probe's, open access or not; the bucket's
  listing is the test) and stores one the bucket holds on the work. When the probe meets a retryable problem (Europe
  PMC held down, 5xx, a timeout), the PMCID comes from NCBI's PMC ID Converter (`NcbiIdConverter`,
  `garrulus.ncbi.idconv.base-url`, `GARRULUS_NCBI_IDCONV_ENABLED` true, `NCBI_EMAIL` blank = no `email` parameter;
  `pmc.ncbi.nlm.nih.gov` spaced 350 ms; batched like the probe, up to 100 DOIs, answers kept in memory for an hour,
  never in `europepmc_probe`); when that fails too, Europe PMC's problem propagates. The fallback says nothing of open
  access, so the Europe PMC route still meets Europe PMC's outage itself. Service register id `NCBI_IDCONV`.

## Institutional route

- Institutional route `INSTITUTIONAL` (M6c, University of Copenhagen subscriber TDM APIs): **off**,
  `GARRULUS_INSTITUTIONAL_ENABLED` (`garrulus.content.institutional.enabled`, false) plus the allow-list
  `GARRULUS_INSTITUTIONAL_PUBLISHERS` (`ELSEVIER`, `WILEY`; empty). **Switch it on only after the KU library has
  confirmed in writing which licences permit text and data mining for this use** (and whether Garrulus counts as
  research under the EU TDM exception, DSM Art. 3; spec "Institutional access"). Elsevier needs `ELSEVIER_API_KEY`
  (+ `ELSEVIER_INSTTOKEN` outside the KU IP range); Wiley needs `WILEY_TDM_TOKEN` and a local GROBID
  (`GARRULUS_INSTITUTIONAL_GROBID_URL`) for its PDFs, else it is not loaded (WARN). Daily caps
  `GARRULUS_INSTITUTIONAL_{ELSEVIER,WILEY}_DAILY_CAP` (500, counted in `institutional_fetch`). It runs last in
  `RESOLVE_CONTENT`, and only when every earlier route answered (not after one was down or waited for its budget,
  nor for a work of the history that still has a PDF to fetch: when all its PDFs have failed, only another
  `RESOLVE_CONTENT` of the work asks this route);
  only for DOIs of an allowed publisher, licence not open, no other full text, not answered within
  `garrulus.content.institutional.refetch-after` (365d) and not FAILED (e.g. a body over the size limit) within 30
  days (a reprocess re-fetch asks again); `freeOnly` does not skip it (no cost per call). Every request is a single
  attempt, audited in `institutional_fetch` (work, DOI, publisher, API, status, bytes, outcome) and counted
  against the cap; 429/5xx/IO or GROBID down defers the task 30 minutes, a full cap to 00:05 UTC, a busy publisher
  lock 5 minutes. A 401, or `garrulus.content.institutional.max-consecutive-403` (5) 403s in a row (rows marked
  REFUSED_SYSTEMIC, which block nothing), turns the publisher off until restart. Its text is closed (spool, finder,
  purge), its abstracts are never stored. `GET /api/admin/status` reports `institutional` (per publisher `today`,
  `last30Days`).

## Licences

- Unmapped licences: a record none of whose licence values maps to a code is counted in `licence_unmapped` (V5; origin
  `CROSSREF` licence URLs, `OAI` dc:rights and JATS license hrefs, `JATS` a content route's `<license>` element, `PMC`
  the bucket's `license_code`; value trimmed, whitespace collapsed, at most 300 characters; `info:eu-repo/semantics/…`
  skipped, every copyright statement one value, also "Derechos de autor …", "Авторське право (c) …" and the like; the
  first record's DOI or id as example). The indexer counts
  in memory (`LicenceMisses`, at most 5,000 distinct values between flushes) and `LicenceMissFlusher` writes every
  `garrulus.licences.flush-interval` (10m) and at shutdown, at most `garrulus.licences.max-per-origin` (2000) values per
  origin; a new value is logged once at INFO ("Unmapped licence from …"). `GET /api/admin/licences?origin=&limit=`
  (most seen first, limit at most 2000) and the admin Status page (top 50) show them: a value that names an open
  licence is a mapping to add. A value that names no licence (a publisher's terms or TDM page, a copyright notice) is
  ignored there (`PATCH /api/admin/licences` `{"origin","value","ignored":true|false}`, `licence_unmapped.ignored_at`,
  V10): still counted, listed only with `?ignored=true` ("Show ignored values"). Crossref licence URLs, OAI and JATS hrefs and the content routes share one parser
  (`LicencePolicy.normalise`/`isCode`/`urlCode`: CC codes, `cc0`, `public-domain` and `ogl`, the UK Open Government
  Licence in any version, from its URL, SPDX id or name; `ogl` is open by default, `GARRULUS_CONTENT_OPEN_LICENCES`
  defaults to `cc-by,cc-by-sa,cc0,public-domain,ogl,boai`; the web shows GOV.UK's OGL symbol, 41px wide as its
  guidelines ask), which also reads deposited forms such as `licenses/bync/4.0/`,
  `licenses/cc-by-nc/4.0/`, "licences" and `share-your-work/public-domain/cc0/`, and SPDX licence pages
  (`spdx.org/licenses/CC-BY-4.0.html`, `.json` or no suffix) as their SPDX id. A journal policy page deposited as the
  licence URL maps only when an admin mapped it (`licence_page`, V34, which took over `licence-pages.tsv`; "Licence
  pages" below): a page naming a CC licence gives its code, one granting reuse in the Budapest Open Access
  Initiative's words alone `boai` ("Open access (BOAI)", open by default); a page that only says the journal is free to
  read stays unmapped. Pages differ per journal on the same platform (the Elpub template
  `/jour/about/editorialPolicies#openAccessPolicy`), so read each one before mapping it.
- Each layer reads its values its own way (`LicencePolicy.layerLicence`): OpenAlex's one value is kept as it is
  (lower-cased); the OAI layer reads a `dc:rights` or JATS licence that names a licence by its code alone ("CC BY 4.0",
  "CC0 1.0", the OGL), a feed also one named in words ("Creative Commons Attribution-NonCommercial 4.0 International");
  every other layer reads URLs and codes. The first value that maps is the layer's licence.

### Licence values and pages

- Values per work (V34): every layer keeps the raw licence values of its record for the work (`licence_value` once
  per distinct value, `work_licence` per work, layer and position; trimmed, whitespace collapsed, at most 300
  characters; copyright statements and `info:eu-repo` access rights left out unless the layer reads them as a licence).
  `work.license` stays the merged licence; a merge of two works moves the values with the sightings (a layer's values
  the survivor has win). Each value keeps the code it last read as (`LicencePolicy.interpret`), its licence page and
  when it was read.
- Reading again: `LICENCE_REINTERPRET` (`{"page":"<key>"}` after an admin's change to a page or the monthly check
  suspending it; `{}` for every value, queued at the indexer's start once per build, key
  `licence-reinterpret:<version>`) reloads the page snapshot (`LicencePages`, also every minute), reads the values
  again and, for each whose code changed, queues `LICENCE_APPLY {"workIds":[…],"withhold":bool,"from":"<old code>"}`
  at REPROCESS for its works, 500 a task, before it writes the new code (a failure leaves the change to be found again).
  In a run for one page, values that still read nothing and are no longer withheld (a suspended page removed) queue
  `LICENCE_APPLY` without withhold, which deletes the blobs kept for their works. A value read for the first time only
  gets its code (the harvest read it already). Values are read again with `LicencePolicy.interpret`: a change to a
  layer's own reading (the OAI and feed word rules, OpenAlex's names) reaches stored works only with their next
  harvest.
- `LICENCE_APPLY` computes each work's licence again from its values (`WorkLicences`: each layer's licence, the best
  access rank wins, the latest record among equal ranks; the access layer without values keeps its licence, and a
  licence of no known layer is kept while no value gives one, but neither keeps a licence equal to `from`: that one
  came from the changed value). PDF
  candidates of a layer (origin = layer, OpenAlex's aside: they carry their location's licence) and the PDFs stored
  from them take the layer's licence as it reads now. When the work's licence changed, `work.license` alone is
  written. The content rows it governs (`OPENALEX_TEI`, `ABSTRACT`, `PDF` through the stored PDF's licence) are decided
  one by one: a row with another licence than the one governing it, or kept under a closed one, takes the new licence,
  also when `work.license` was right already:
  - no longer open: the row is no longer kept (`retained = false`), so the web stops serving it at once. Withhold (a
    suspended page) keeps the blobs, so a confirmation brings the row back without a fetch; otherwise (a page recoded
    or removed, a parser change) the raw and document blobs are deleted when no other kept row references them, those
    of rows withheld earlier too (also when the licence did not change; partial indexes on `content` keep the check
    cheap). Blob deletion runs after the commit and again on a redelivered task; `RESOLVE_CONTENT` is queued in the
    transaction.
  - open again: a row whose blobs are still there is kept again; one whose blobs are gone, or a work that opens with
    no full text kept, is fetched again (`RESOLVE_CONTENT {"workId":n,"freeOnly":true}` at REPROCESS, key
    `resolve:licence:<workId>`; the PDF route converts a PDF it stored without downloading it).
  - a work with a stored PDF queues the day's `PDF_STORE_SYNC`, which moves the file between the open and closed trees.
  A harvest that changes the licence of a work already resolved (`WorksPager`, `OPENALEX_RECHECK`) queues
  `LICENCE_APPLY {"workIds":[n],"withhold":false}` with its own priority, key `licence-apply:<workId>`, in its
  transaction: the full text kept as `cc-by` goes when the work turns out to be `cc-by-nc`, and one that was closed is
  fetched again when it opens (a work with nothing but its abstract is not asked for again).
  Title, abstract, names, the index, search and alerts do not change: a work under a suspended page is still public,
  indexed and in digests; only its full text is not kept or served.
- Works stored before V34 have no values until their next harvest. The one-off `LICENCE_BACKFILL` (running.md, only
  with Markus's go-ahead) fills their `CROSSREF` values from Crossref, 100 DOIs a request, and applies them.

### Licence pages

- A journal policy page counts as a licence only once an admin mapped it (`licence_page`: page key, code, read URL,
  optional CSS selector, the confirmed policy text and its hash, state `ACTIVE` or `SUSPENDED`; every change in
  `licence_page_event` with its actor, the admin's ORCID or `token`). V34 moved the 18 pages of `licence-pages.tsv`
  there without a hash: their first check sets it (`BASELINE`); the Elpub pages are read at `#openAccessPolicy`, the
  section their deposited URLs name.
- Mapping a page (admin Status page, Licences tab; also "Map" on an unmapped URL value): the indexer reads the page
  (`LICENCE_PAGE_READ {"readId"}`, LIVE, `licence_page_read`, purged after 30 days) under the crawling policy and
  extracts the policy (`PolicyExtractor`: a selector; else the element the URL's fragment names, a container or a
  heading's section; else a heading naming the policy, "open access", "открытого доступа", "свободного доступа",
  "licence", "лицензия"; else the main content, `[role=main] .page`, `main`, `article`, `[role=main]`; else none). The
  admin reads the text, picks a code and saves; the text and its SHA-256 become the confirmed policy.
- Monthly check (`LICENCE_PAGE_CHECK`, `GARRULUS_LICENCES_PAGE_CHECK_CRON`, `0 0 4 1 * *` UTC, behind the harvest
  switch): each page is read again and only its policy text compared, so a redesign of the site does not count.
  `SAME` changes nothing; `CHANGED` or `NO_POLICY` suspends an active page (notice `LICENCE_PAGE_CHANGED`);
  `UNREACHABLE` suspends only after 60 days without an answer (notice `LICENCE_PAGE_UNREACHABLE`). A suspended page
  maps to nothing: its values are read again (`LICENCE_REINTERPRET {"page"}`) and its works' full text is withheld
  (blobs kept). It stays suspended, even when its text returns, until an admin confirms it (the new text becomes the
  confirmed one), changes its code or removes it; confirming brings the withheld rows back without a fetch.
