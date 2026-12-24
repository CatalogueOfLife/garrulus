# Repository layers

Zenodo, DataCite and J-STAGE (M6d phase 5, ADR-0013 amendment).

- Repository layers (M6d phase 5, `layer/zenodo`, `layer/datacite`, `layer/jstage`, ADR-0013 amendment; ranks and merge
  rules in `docs/merge-ranks.md`): `DATACITE(2, 3)`, `JSTAGE(3, 2)`, `ZENODO(4, 4)`; one LIVE job per ACTIVE route of a
  harvestable journal, `HARVEST_JSTAGE=2` in the type limits (a server that sets `GARRULUS_INDEXER_TYPE_LIMITS` itself
  adds it). Base URLs are configured services (no robots.txt): `garrulus.zenodo.base-url` (zenodo.org, spaced 2 s: 30
  anonymous requests a minute), `garrulus.datacite.base-url` (`https://api.datacite.org`), `garrulus.jstage.base-url`
  (`https://api.jstage.jst.go.jp`); J-STAGE's article pages are journal-site fetches under the crawling policy
  (`garrulus.jstage.page-base-url`, `https://www.jstage.jst.go.jp`; `garrulus.jstage.page-requests-per-run`,
  `GARRULUS_JSTAGE_PAGE_REQUESTS_PER_RUN`, 50 per job in LIVE and ONBOARDING; a BACKFILL job reads every entry of an API
  page that wants its page, the budget being per API page; each work once in 180 days, `text_lookup` `JSTAGE_PAGE`). No PDF
  is fetched. Work schemes `ZENODO` (label "Zenodo", a record id, `https://zenodo.org/records/{v}`) and `JSTAGE`
  (label "J-STAGE", `<cdjournal>/<vol>/<no>/<article code>`, `https://www.jstage.jst.go.jp/article/{v}/_article`);
  DataCite records carry their DOI only. JATS abstract sources `ZENODO`, `DATACITE`, `JSTAGE`.
  - `ZENODO` route `{"community":"zoonova"}` and/or `{"journalTitle":"Basteria"}` (an AND): articles only, RDM JSON
    (`Accept: application/vnd.inveniordm.v1+json`), 25 a page, a window of 9,000 records is cut by day
    (`<page>@<day>`). A community is read through `/api/communities/<id>/records` (an unknown one answers 404: route
    BROKEN; `communities=` would silently answer all of Zenodo and is never used). A title route keeps only records
    whose `journal:journal` title has the route title's `JournalTitleKey` or cites it (", ENTOMOLOGY"); its
    verification sees the newest 25 hits only (the admin can set it ACTIVE). Plazi's citation-line description is no
    abstract. A new Zenodo version of a Zenodo-DOI-only record may create a second work (known limit).
  - `DATACITE` route `{"prefix":"10.48716"}` or `{"client":"…"}`, optional `urlHost` (shared prefix), `types`
    (default `JournalArticle`, `Text`), `query`; cursor paging of the DOIs updated in the window; a cursor that does
    not move ends the job normally (WARN).
  - `JSTAGE` route `{"cdjournal":"venus"}`; asked by publication year: a LIVE job from the year before its window on
    (December issues go online in January); ERR_001 (HTTP 200) means no hits: an unknown code fails verification and
    breaks the route, an empty year is probed over all years and ends the job DONE. The abstract and date come from the
    article page; the Japanese title is ORIGINAL only when the page declares `ja`. Its WebAPI terms (read 2026-12-10,
    `docs/archive/dev-checks/m6d-dev-check.md`): non-commercial use needs no application; "Powered by J-STAGE" linked to J-STAGE is
    required (a work J-STAGE saw shows it beside "Sources", and the Attributions page `/attributions`, linked from the
    footer, credits J-STAGE with its terms and every other data source, one heading and paragraph each in alphabetical order, without a "Powered by" line); information from the API may not be stored on a server for 24 hours or more (Art. 3.5), which the layer
    does, so it stays off on garrulus.app (`GARRULUS_LAYERS_JSTAGE_ENABLED=false`) until that is resolved.
- Seed and one-off for the research's routes (2026-12-09): the end of `routes-seed.tsv` (`SeedRoutesFileTest` holds every
  row to the indexer's route rules); `scripts/m6d-research-journals.sh [--dry-run]` (`GARRULUS_URL` and `ADMIN_TOKEN`
  from the environment only; `--dry-run` prints the calls and needs neither) adds the journals Garrulus lacks (ISSN
  ones by `POST /api/admin/sources`, a 409 is "known"; the five without ISSN with their route) and queues
  `SEED_ROUTES`; run it once after the deploy with Markus's go-ahead, and `SEED_ROUTES` again once the `ADD_SOURCE`
  tasks have run.
