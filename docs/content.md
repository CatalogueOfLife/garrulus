# Content

Abstract top-ups, Europe PMC and PMC, the institutional route and licences. The PDF route is pdf-route.md.

## Abstract top-up

- Abstract top-up (M6c, `content/topup`, ADR-0010): after the full-text routes, for a work still without an abstract,
  Europe PMC (keyless; `GARRULUS_TOPUP_EUROPEPMC_ENABLED`, `garrulus.content.topup.europepmc.enabled`, default
  true), Springer Nature Meta (`SPRINGER_API_KEY`, free, blank = off; `GARRULUS_TOPUP_SPRINGER_DAILY_CAP`
  100, `api_usage` `SPRINGER_META`), SciELO (`GARRULUS_TOPUP_SCIELO_COLLECTIONS`, `<doi prefix>=<collection>`,
  default `10.1590/=scl`; the PID is the Crossref `alternative-id` of the DOI, the article must carry the same DOI; also asked for parallels and the declared language), CiNii Research (`CINII_APPID`, free,
  blank = off; only abstracts flagged `allow`). Each service at most once in 180 days per work (`text_lookup`; outages
  and spent caps are not remembered; a NO_TEXT work that met either gets the delayed recheck). Base URLs
  `garrulus.content.topup.{springer,scielo,cinii}.base-url`. OAI JATS (`OAI_JATS`) is the first full-text route
  for journals with a `jats` OAI route; it asks nothing with `GARRULUS_LAYERS_OAI_ENABLED=false` or for a CEASED
  journal. A TEI newly reported by OpenAlex re-resolves a
  work (`RESOLVE_CONTENT {"tei":true}`, REPROCESS) at most `GARRULUS_CONTENT_TEI_RECHECK_PER_DAY` (200) a day.

## Europe PMC and PMC

- Europe PMC by DOI (`EuropePmcProbe`, ADR-0012): the Europe PMC route, the PMC route and the Europe PMC abstract top-up
  read one answer per DOI from `europepmc_probe` (V12). A DOI without a fresh answer is asked together with up to 19
  DOIs of the next due `RESOLVE_CONTENT` tasks (`DOI:"a" OR DOI:"b"`, `resultType=core`, one batch at a time), so
  www.ebi.ac.uk gets about one search per 20 works at its 200 ms spacing. Answers are kept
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
  `RESOLVE_CONTENT`, and only when every earlier route answered (not after one was down or waited for its budget);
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
  `licenses/cc-by-nc/4.0/`, "licences" and `share-your-work/public-domain/cc0/`; A journal policy page deposited as the licence URL maps only when listed in
  `indexer/src/main/resources/licence-pages.tsv` (page without scheme, query and fragment → code, read by hand): a
  page naming a CC licence gives its code, one granting reuse in the Budapest Open Access Initiative's words alone
  `boai` ("Open access (BOAI)", open by default); a page that only says the journal is free to read stays unmapped.
  Pages differ per journal on the same platform (the Elpub template `/jour/about/editorialPolicies#openAccessPolicy`),
  so read each one before listing it.
