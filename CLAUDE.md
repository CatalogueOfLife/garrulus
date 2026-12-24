# CLAUDE.md

**Garrulus** follows the journals of biodiversity science, finds scientific names (plus nomenclatural acts and the
article's verbatim classification) in abstracts and open-access full text, organises them on the latest COL XR, and
notifies users who follow taxa, journals or names. It also builds a public name–literature index.

**Naming:**
- **Everything says `garrulus`:** Java packages `org.catalogueoflife.garrulus.*`, artifactIds `garrulus-*`, the
  database and its role, and the public GitHub repository `CatalogueOfLife/garrulus`.
- **Public name "Garrulus"** (the European jay): everything users see. That covers the UI, logo, page titles, emails,
  feeds, public URLs and the outgoing HTTP User-Agent `Garrulus/<version> (+https://www.catalogueoflife.org)`.
- **Configuration:** properties `garrulus.*`, environment variables `GARRULUS_*` (Spring's
  relaxed binding maps one onto the other). Other variables keep their service names (`ORCID_*`, `OPENALEX_API_KEY`,
  `FINDER_DICTIONARY`, `GNFINDER_URL`, `ADMIN_TOKEN`, ...).
- **Deployment (decided 2026-11-26):** https://garrulus.app on a GBIF VM. Deploy files and folders say `garrulus`:
  the deploy repo folder `garrulus/` (units, `garrulus.env`, vhost, VM setup in its `README.md`), systemd units
  `col-garrulus-{web,indexer,gnfinder}`, `/home/col/bin/garrulus` (jars, env), `/home/col/garrulus` (spool,
  dictionary), blobs on NFS. web on 127.0.0.1:8120 behind Apache (`server.forward-headers-strategy: native`), indexer
  on 8121. The `Jenkinsfile` deploys with `TARGET` `all`/`web`/`indexer` (default `none`, build only).
- **Brand:** logo, colour tokens (black, white, one red), typeface and the Mantine theme are in `docs/brand/` and
  `frontend/src/styles/tokens.css`. Take colours from there; never invent new ones.
- **Two designs (2026-12-05):** visitors switch in the footer between Newspaper (default since 2026-12-11) and Archive. Newspaper is direction C
  of the mockups, there called Review: Archivo headlines, Source Serif 4 text, masthead, front page in columns; same colours. Type comes from
  the role tokens `--gr-font-text/-head/-ui` (Newspaper overrides them under `[data-gr-design='newspaper']`); `docs/brand/README.md`.
  Any page accepts `?design=newspaper|archive` (any case) for shared links: that tab shows the design (sessionStorage
  `garrulus-design-tab`, above the saved choice in localStorage, which it never changes) and the parameter leaves the
  address (`index.html` on load, `useDesignParam` on navigation); choosing in the footer ends it. The app's own links never add it.

**Status (2026-12-15):** design approved 2026-11-14; milestones M0 to M6e and M7 (the trained judge) are built, and
https://garrulus.app is the only installation (no test server; unadvertised, brief breakage is acceptable). The
OpenAlex backfill of 2010 to 2026 has run there for the journals followed until 2 December. History (Markus, 2026-12-24): first
complete since 2000, then as far back as possible within 20 TB (`docs/research/2026-12-24-throughput-and-history.md`). The work search runs on Elasticsearch (ADR-0016, deployed 2026-12-15).
Roadmap: M8 is the portal widget. What waits for Markus's go-ahead, never done without it:
- `SEARCH_SCALE_TEST` and the migration that drops `work.fts` (`docs/search.md`; it takes the next free number when written).
- PDFs beyond 20 TB (agreed 2026-12-24). Before the full import of the years before 2000, measure a slice and forecast again.
- `LICENCE_BACKFILL` after the V34 deploy (`docs/running.md`, licence task types).
- The first `PDF_PENDING` catch-up after the PDF route's deploy (`docs/pdf-route.md`).
- Live checks of `feed-templates.tsv` rows and the GBIF steps of the feed and HTML adapter dev checks
  (`docs/archive/dev-checks/m6d-dev-check.md`, `m6e-dev-check.md`); HTML adapters ship with no routes.
- `scripts/m6d-research-journals.sh` (`docs/repository-layers.md`), journal merges, re-sampling speed-ups.
- The institutional (KU) route stays off until the KU library confirms in writing which licences permit TDM
  (`docs/content.md`). (J-STAGE has been on on garrulus.app since 2026-12-11, by Markus's decision; its WebAPI terms:
  `docs/repository-layers.md`.)
- One open question in `docs/archive/dev-checks/m6c-dev-check.md`.

ZOBODAT is live on garrulus.app, by Markus's decision (confirmed 2026-12-24); the agreement and its pace: `docs/adr/0017-zobodat.md`.
`garrulus.zobodat.enabled` stays off by default, so local runs send the site nothing.

## Commands

Prerequisites: `sdk env` (JDK 25 from `.sdkmanrc`), Docker (OrbStack works), Node 24 for the frontend.

```
docker compose up -d db es                          # db 5434, Elasticsearch 9200 (the work search; add --profile grobid / annotate / mail for 8070 / 8090 / 8025)
gnfinder -p 8778                                    # native gnfinder, see "gnfinder" below (not in docker)
mvn -B verify                                       # all unit tests and ITs (ITs use Testcontainers)
mvn -B -pl <module> -am verify -Dit.test=<Class>    # one IT
mvn -B -pl eval -am verify -Pgrobid -Dit.test=GrobidIT   # GrobidIT only runs with -Pgrobid (1.2 GB image)
FINDER_DICTIONARY=$PWD/eval/work/dictionary-<key>.bin mvn -pl finder-service spring-boot:run   # finder service on 8095 (absolute path: it runs in finder-service/)
mvn -B -DskipTests install                          # once on a fresh clone and after changing store: -pl resolves siblings from ~/.m2
                                                    # (needs clb-bom/nomenclature 1.7.1-SNAPSHOT: GBIF snapshot repo, else see below)
mvn -pl indexer spring-boot:run                     # indexer on 8081 (127.0.0.1)
mvn -pl web spring-boot:run                         # web on 8080
cd frontend && npm install                          # once
cd frontend && npm run dev | npm test | npm run build   # Vite on 5173, proxies /api to 8080
```

## Working rules

- Local manual runs use `SERVER_PORT=18080` (web) and `GARRULUS_INDEXER_PORT=18081`, never 8080/8081 (a CLB
  `WsMatchingServer` may hold them). Admin calls need `ADMIN_TOKEN` on `web` and the header `X-Admin-Token`
  (`docs/running.md`, "Harvesting by hand and admin endpoints"). Against 18080, start Vite with a scratch config whose
  proxy targets it, on 127.0.0.1:5173; never edit `vite.config.ts` for it.
- Both apps read a local `.env` (git-ignored, `.env.example`). Give both the same absolute `GARRULUS_BLOBS_DIR`.
- Task delivery is at-least-once: every handler is idempotent. Queue order is priority (`LIVE`, `REPROCESS`,
  `BACKGROUND`, `BACKFILL`), then `run_after`, then id; `BACKFILL` is only the history. Follow-ups inherit their parent's
  priority and `run_after`.
- Schema changes are new Flyway migrations in `store` (`V<n>__…`); never edit an old one. Deploy the indexer first when a
  migration is added (`web` validates, the indexer migrates).
- Search schema: a change to `works-index.json` fails `SearchSchemaTest` until `SearchSchema.VERSION` is bumped or the
  hash updated; a commit that bumps it says "search schema vN: deploy the indexer first" and deploys in two steps
  (`docs/search.md`).
- Jenkins builds only when Markus starts it (`TARGET`); a push deploys nothing.
- Every new public GET under `/api` goes into `web/src/main/resources/static/api/openapi.yaml` (`OpenApiCoverageTest`).
- New design specs and plans go to `docs/superpowers/specs` and `docs/superpowers/plans` while in work; once built,
  move them to `docs/archive/specs` and `docs/archive/plans`. Keep this file short: behaviour and configuration
  belong in the reference files below, updated in the same commit as the code they describe.

## LibreTranslate

Machine-translated English titles (`TRANSLATE_TITLE`, ADR-0010) come from a local LibreTranslate 1.9.6 with Argos
models, run natively like gnfinder (no docker); `web` never calls it, and abstracts are never sent to it. Install it into
its own Python virtual environment:

```
python3 -m venv ~/.local/libretranslate && ~/.local/libretranslate/bin/pip install libretranslate==1.9.6
~/.local/libretranslate/bin/libretranslate --host 127.0.0.1 --port 5055 --load-only zh,ja,ru,en   # models load at first start
curl -s localhost:5055/languages      # check
```

- `--load-only` limits the models (memory); the VM loads the languages of the non-English titles it holds (the list in
  `.env.example`). Keep `en` in it: translations go into English only.
- Locally it is started by hand when needed, never as a login service: `nohup ~/.local/libretranslate/bin/libretranslate
  --host 127.0.0.1 --port 5055 --load-only zh,ja,ru,en > data/run/libretranslate.log 2>&1 &` (stop with
  `pkill -f 'libretranslate --host'`). The VM runs it as a systemd unit. Bind 127.0.0.1 and keep port 5055 closed to other hosts (firewall), as for gnfinder.
- The indexer uses it only with `GARRULUS_TRANSLATION_ENABLED=true` and `GARRULUS_TRANSLATION_URL`
  (`http://127.0.0.1:5055`); its own HTTP client, not `PoliteHttp` (loopback). Its `/languages` codes are normalised
  (`zh-Hans`/`zh-Hant` → `zh`, `nb` → `no`) and its own code is sent back on `/translate`. A new LibreTranslate or model
  version: change `GARRULUS_TRANSLATION_MODEL` (stored with every translation; a translation dropped for a lost name
  is remembered per model in `text_lookup` `TRANSLATE:<model>`) and run `TRANSLATE_TITLE {"all":true}`.

## gnfinder

gnfinder runs natively in development and in production (a systemd unit on the GBIF VM); docker only builds it for the
integration test `GnfinderClientIT` (`docker/gnfinder/Dockerfile`, which pins the version). v1.5.0 has no released
binary, Homebrew's `gnames/gn` tap is at v1.3.0, so install the tag with Go:

```
CGO_ENABLED=0 go install -ldflags "-X github.com/gnames/gnfinder/pkg.Version=v1.5.0" github.com/gnames/gnfinder@v1.5.0
gnfinder -p 8778        # GNFINDER_URL default http://localhost:8778; check: curl localhost:8778/api/v1/version
```

- Locally it is started by hand when needed, never as a login service: `nohup gnfinder -p 8778 > data/run/gnfinder.log
  2>&1 &` (stop with `pkill -f 'gnfinder -p 8778'`). Only production runs it as a service (systemd).
- gnfinder has no bind-address option and listens on all interfaces: keep port 8778 closed to other hosts (macOS
  firewall locally, a firewall rule on the VM).
- A version change: bump `GNFINDER_VERSION` in the Dockerfile, the image tag in `GnfinderClientIT` and the tag above,
  then `go install` again (and restart it). The gnfinder version is not part of the finder `configHash`.

**CLB snapshot modules.** `clb.version` is `1.7.1-SNAPSHOT`; `vocab` (`TaxGroup`) and `nomenclature`
(`TaxGroupAnalyzer`) come from the GBIF snapshot repository. When that repository is unreachable (it refused connections
on 2026-11-15), install them from a CLB backend checkout: `mvn -q -DskipTests -pl nomenclature -am install` in
`~/code/col/backend` (reads the checkout only). A fresh clone needs one of the two before the first build.

## Reference (`docs/`)

Read the file for the part you work on; each keeps the detail this file used to hold.

| File | What it covers |
|---|---|
| `docs/running.md` | Configuration of both apps, the task queue, task types, harvesting by hand, admin status, services, search and tasks endpoints |
| `docs/services.md` | The indexer's service register: failures, fail fast, holds, "Test now" |
| `docs/harvest.md` | Harvest switch and crons, OpenAlex/Crossref, layers and routes, crawling policy, `URL` identifier, coverage monitor, redirects and trusted hosts |
| `docs/feeds.md` | Feed layer, publisher feeds, site lookup, `feed-templates.tsv`, feed discovery |
| `docs/repository-layers.md` | Zenodo, DataCite, J-STAGE |
| `docs/html-layer.md` | Per-site HTML adapters and how to add one |
| `docs/content.md` | Abstract top-ups, Europe PMC probe and PMC bucket, institutional route, unmapped licences |
| `docs/pdf-route.md` | PDF candidates, GROBID, PDF store, landing fallback, PDF tasks |
| `docs/indexing.md` | Matching, XR switch, backfill, reprocessing, identifier lookups, languages, salience |
| `docs/journal-registry.md` | ISSN-L, discovery origins, sampling and score, identification and folds, ceased journals, disciplines |
| `docs/journal-levels.md` | Follow state (tier) versus measured level |
| `docs/journal-admin.md` | Admin journal endpoints: list, edit, add, homepages, merge and aliases |
| `docs/search.md` | Elasticsearch work search: documents, outbox sync, rebuild, schema version, scale test |
| `docs/public-api.md` | Public API, feeds, accounts, registrations and alerts |
| `docs/eval.md` | The `eval` CLI: corpora, runs, mode B, tuning, the trained judge |
| `docs/merge-ranks.md` | Which layer's value a work keeps |
| `docs/tuning.md`, `docs/judging.md`, `docs/false-hits.md` | Tuning hand-over, M7 judging, false hits seen in production |
| `docs/design.md`, `docs/adr/`, `docs/brand/`, `docs/research/` | Design, decisions, brand, research behind the layers |
| `docs/archive/` | Finished specs, plans and milestone dev checks (history; open GBIF steps are in the m6d and m6e checks) |

## Modules

- `finder-api`: `NameFinder` SPI, the document model and its JSON contract `finder-api.yaml`, and the act marker
  table `ActPatterns` (also used by `web`).
- `finder-core`: `PipelineNameFinder` (built by `PipelineFactory`), the generators (gnfinder client or our own
  dictionary-free `ShapeGenerator` (SHAPE, off in the defaults: measured as a gnfinder replacement and not adopted,
  ADR-0011 and `docs/replace-gnfinder-results.md`), COL dictionary, suffix, markup), the stages, the judge SPI, the JATS/TEI converters
  and `RemoteNameFinder`. `NameShape.follow` is the name grammar the dictionary, italic and SHAPE generators share
  (subgenus also after an abbreviated genus, interposed qualifiers cf./aff./nr./gr., infrageneric ranks sect./ser./subg.,
  named hybrids ×). Judge evidence beyond the generators: context (`Citations`, initials, group and rank words, act
  markers, classification parentheses, example cues), `DocumentEvidence` (the word vouched for elsewhere in the document,
  or written in lower case there) and the `Lexicon` of author surnames and places. `OtuIdentifierGenerator`
  emits BOLD BINs and UNITE SH codes as certain `NameKind.OTU` mentions (`hints.scheme`) that bypass merge, parser and judge;
  the eval scorer counts them apart from names. `AllCapsNames` handles all-caps text, where gnfinder reads every word as
  a uninomial ("PEGANUM HARMALA" as Peganum and Harmala): a COL genus-epithet pair is joined into one binomial, and a
  multi-word name found in mixed case elsewhere in the document is copied (`hints.caseFrom`; the copy takes its source's
  outcome and is never judged on its own). Title case is not handled.
- `finder-service`: thin HTTP wrapper exposing `/v1/find` (plus `/find/text`, `/find/jats`), reusable by CLB and Blixa.
- `search`: the Elasticsearch side of the work search, used by both apps (`org.catalogueoflife.garrulus.search`): `SearchProperties`,
  `SearchSchema` (version, alias and index names), the clients (`SearchConfig`), the documents (`doc/`: `WorkDocLoader` builds
  them from Postgres, `WorkDocWriter` writes bulks), the queries (`query/`: `WorkSearch`, `FilterQueries`, `Facets`,
  `JournalFacts`), index administration (`admin/`: `SearchIndices`, `DiskCheck`) and `works-index.json`. Needs `store`; `web`
  searches through it, the `indexer` writes through it.
- `store`: the shared schema, Flyway migrations and MyBatis mappers; used by both apps.
  The migrations were squashed into one baseline `V1__initial_schema.sql` on 2026-11-26, before the first deploy;
  every schema change from now on is a new `V2`, `V3`, ... (never edit V1 again). Postgres 19 everywhere (VM,
  `docker-compose.yml`, Testcontainers).
- `indexer`: the worker app for harvesting, analysis and matching; applies the Flyway migrations; port 8081, bound to 127.0.0.1.
- `web`: the user-facing read app and the admin task endpoint; validates the schema but does not migrate; port 8080, bound to 127.0.0.1.
- `eval`: evaluation harness for the finder: corpora, scorer, reports, mode B and tuning (see above).
- `frontend`: Vite, React and Mantine SPA (not a Maven module).

## Read first

- `docs/design.md`: the approved design. Goals, constraints, components, data model, workflows, roadmap.
- `docs/merge-ranks.md`: which layer's value a work keeps, field by field (layer ranks, abstract ranks, fill-only
  fields, the language order). **Update it in the same commit** as any change to `Layer`, `WorkMerger`, the abstract
  ranks, `LanguageDecider.DECLARED_ORDER` or the top-up rules; `MergeRanksDocTest` checks the layer table.
- `README.md` "Protocols" and "Configuration", and the web page `/protocols` (`frontend/src/pages/ProtocolsPage.tsx`).
  **Update them in the same commit** as a change to what Garrulus reads, honours or offers (a new layer, service, format,
  crawling rule, endpoint or feed) or to an environment variable. `ProtocolsDocTest` fails for a `Layer` missing from
  the README or the page (`layer: 'CODE'`); `ConfigurationDocTest` fails for an `application.yml` variable missing
  from the README, one it no longer reads, or a property or default that differs. A variable no `application.yml`
  names (relaxed binding, tools) goes under "Not in application.yml".
- `docs/adr/`: later decisions, one file each (0004: onboarding gate, harvest windows, budget, keyless limits; 0005:
  index pipeline, spool, XR pin, placement, salience, categorisation, OpenAPI; 0008: work identity, layered harvest, routes, coverage;
  0009: journal registry and its fold, discovery, registration, the SSRF design, admins and notices, disciplines, sampling, ceased journals;
  0010: identifier schemes and lookups, language decision, English and machine titles, abstract top-ups, the KU route, mentioned-in;
  0011: gnfinder kept, with our own name grammar, evidence and the judge in `pipeline-defaults.json`;
  0017: ZOBODAT, the agreement, its pace and the one answered challenge).

## Ground rules (from the design)

- **Stack:** Blixa's stack (`~/code/col/blixa`): Spring Boot 4.1, **JDK 25**, MyBatis, Flyway, Postgres 19,
  React + Mantine. CLB modules and name-parser versions come from `org.catalogueoflife:clb-bom` via one `clb.version`
  property.
- **Two Spring Boot apps sharing one database.** They never call each other.
  - `web`: user-facing, mostly read, always on.
  - `indexer`: harvesting, analysis, matching; can be stopped at any time.
  - The schema lives once, in the shared `store` module.
- **Free by default.** Nothing may depend on a paid or metered service.
  - Every such integration (OpenAlex beyond the free allowance, OpenAlex content downloads, LLM judge) has a config
    switch and a cost cap.
  - The backfill uses free sources only.
- **The name finder sits behind the `NameFinder` SPI and its JSON contract** (`finder-api`), so alternative
  implementations can be swapped in. The default is gnfinder plus our own stages.
- **Never store a name that doesn't point at an exact span of source text.** No LLM-invented names.
- Keep full text only for open-licensed works; for everything else, only derived data and short snippets.
