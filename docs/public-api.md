# Public API, accounts and alerts

## Public API (`web`, no token)

`/api/works` (filters `taxon`, `name`, `code`, `taxgroup`, `subfield`, repeatable `level`, `oa`, `country`, `source`,
`yearFrom`, `yearTo`, `hasActs` (an act of the work's own, `work.has_acts`; with `taxon`, `name` or `taxgroup` the act
must be on a name of it, under the taxon, the name itself or a main subject of the group, that meets the other name
conditions (`mainSubjectOnly`, `mentionedIn`) outside the references, `actsOnNames` in `SearchMapper.xml` and `FilterQueries.actsOnNames`
in the search module, which agree (`WorkSearchAgreementIT`): the list, its facet, the feeds and `/api/taxa/{colId}/works` are
Elasticsearch queries now, the SQL is only the follow matching's; what a follow's "new names only" and the tree's `act_works` count, so a new mite
that names its host plant is no act paper of the plant; decided 2026-12-14; `actType` the same, an act of that type),
`hasNames`, `hasSpecies` (a species-level name in title or abstract outside the
references, as the journal levels count; the journal page's "Show papers" toggles and its clickable year chart use it with
`hasNames`, `hasActs` and the year, 2026-12-14), `actType`, `mainSubjectOnly`, `q`, `identifier=<SCHEME>:<value>`, repeatable
`mentionedIn` (`TITLE`, `ABSTRACT`, `BODY`; any suffices; also on `/api/taxa/{colId}/works`); `limit` ≤ 100,
`offset` ≤ 10000; repeatable `facet`; the `mentionedIn` facet gives TITLE, ABSTRACT and BODY, each the total with that part alone, ignoring the request's own `mentionedIn`, as one `filters` aggregation of three nested queries: its name conditions repeat those of the filter), `/api/works/{id}`, `/api/names?q=`, `/api/names/{id}`, `/api/taxa/{colId}/works` (`mainSubjectOnly` defaults
to true), `/api/taxa/{colId}/stats`, `/api/sources` (`q` = part of the title, or an ISSN with or without the hyphen; filter `publicationStatus`; ceased journals are listed), `/api/sources/{id}` (a merged-away id answers its survivor, with the survivor's id; likewise `/feeds/source/{id}.atom`, the `/source/{id}` link preview (canonical and `og:url` name the survivor), `/api/works?source=` and a SOURCE follow of a removed id, which follows the survivor; redirect chains collapse; a survivor that is not public (inactive, or not followed) answers 404 on `/api/sources/{id}`, the source feed and the preview, while `/api/works?source=` and a SOURCE follow resolve to it without that check; the SPA replaces the address), `/api/xr`, `/api/info` (`firstYear`),
`/api/stats/taxa` (the taxon tree, 2026-12-14, spec `docs/archive/specs/2026-12-14-taxon-tree-design.md`: `taxon`
= focus, `source` (a journal, all years) or `collection` (its journals, summed) or `yearFrom`/`yearTo`, not both (400), `hasActs=true` (counts `act_works`, V32:
papers with an act on a name under each taxon; `false` is a 400), `all`; answers the path from the lowest
common root to the focus and the focus's children, first 20 by works; several top taxa share a root "All" with null id
and count; an unknown focus is 404; read only from `taxon_node` and `source_taxon_stats` (V31, rebuilt by the nightly
`REBUILD_STATS` with `taxon_stats`, from the current release's `name_match` classifications, synonyms no nodes) and
`taxon_stats`, never counted live; the SPA's "Taxa" tree in the search sidebar shows only while the other filters are at
most years, one journal and `hasActs=true` (`treeScope`), the journal page's always shows the journal over all years and
follows its "With nomenclatural acts" toggle; a click sets the
`taxon` filter), `/api/stats/languages` (works per language and year, `taxgroup/code/country/yearFrom/yearTo`; read from `language_stats`, as are a taxon's and a source's `languages` from `taxon_language_stats` and a live per-source count; `REBUILD_STATS` fills them), repeatable `language` filter and facet on works (`none` = undecided; the facet shows undecided as `''`), `taxgroup=none` for works none of whose main subjects has a group (the taxgroup facet counts them as `''`; the UI's "Unknown", which offers no feed or follow), `/api/vocab/taxgroup`, `/api/vocab/discipline` (`discipline` is an alias of the `subfield` filter; a retired code resolves to
its replacement). `level` (`LevelParam`; works, `/api/sources`, the four feeds as `?level=`): repeatable, any case, an exact match on the
journal's measured level, values OR-ed (`level=TAXONOMIC&level=SPECIES` is both, not "SPECIES or better"); `none` (the empty
value of the facet) selects journals with level `NONE` or none measured; an empty `level=` or an unknown value is a 400
(`unknown level X`); without it every listed work shows whatever its journal's level, and the `level` facet counts
`COALESCE(NULLIF(level,'NONE'),'')`. A follow's filter key `level` takes one value (or `none`), checked against the journal's
level when the hit is matched (`HitMatcher`). Journal items and details carry `level` (null for `NONE` or unmeasured) and
`speciesPerWork`/`actShare` in place of `tier` and `journalType`; `/api/taxa/{colId}/works` takes no `level`. The SPA's sidebar
facet "Journal level" is multi-select, the follow dialog has a "Journal level" select, and the Journals page a segmented
All/Taxonomic/Species/Broad control (All sends no `level`); the About page explains the three rules. `hasNames` (and its facet) reads `work.has_names` (V24): the work has a main-subject name outside the
references (what `mainNames` shows), set by `IndexMapper` with codes, taxgroups and `has_acts` (index, rescore, XR
placement). Absent, the API lists every work; the SPA's work list (both designs) sends `hasNames=true` unless its address
says `hasNames=all` (sidebar "Names": "Has scientific names", on by default, and "Has nomenclatural acts"). The Newspaper
front page gives its six big slots to works with acts, then works with a main name of a species or below (`isSpeciesLevel`:
the usage's rank, else the parsed one, else the binomial shape), then the newest others (`arrangeFront`). Work and journal details carry `identifiers` (scheme, label, value, url); a work detail also
`languageSource`, `titleLang`, `abstractLang` and `titles`/`abstracts` with their `kind` (ORIGINAL, PARALLEL, MACHINE: a
machine translation is always labelled). Only
`INDEXED` works are listed; taxon filters ignore names that occur only in references. The full text of a work is served
only when its content is retained (open licence). `/api/works/{id}` sends the abstract (the Crossref JATS one as plain
paragraphs, else OpenAlex's) with `abstractMentions` (stored mentions located by verbatim, like `titleMentions`) and,
when no text is served, one body `snippets` entry per name (never title, abstract or references). The act markers
("sp. nov.") are not stored: `abstractActs` and the `acts` of text blocks and snippets find them again with
`ActPatterns` (in `finder-api`), each going to the nearest name before it with that act, as `ActTagger` does. `/api/names?q=` (Postgres, cancelled after 5 s with a 503) takes at most 200 names that start with
`q` (`name_string_lower_idx`, V43) and, from 4 characters on, 200 similar ones, ranks them by their works of the last 5 years
(`name_ubiquity`, nightly) and counts the works of the returned ones live. `q`
searches the title, the English title and the same abstract, JATS first (the index's `text` field, analysed like `work.fts`'s
`simple` configuration; `q` keeps `websearch_to_tsquery` words, quoted phrases, `or` and `-word`; `workMatches` still reads `work.fts`; at most 500
characters, a longer `q` is a 400: Elasticsearch's clause limit would otherwise answer it as "search is unavailable"). `/api/works/{id}` also carries `provenance`: `layers` (per harvest layer that saw the work, in the order first seen: layer, label, first seen, a record link built from the work's identifiers (null without one), roles `metadata`/`abstract`/`fulltext`) and top-level `abstract` and `fulltext`, which name a top-up or content route that is no layer (Europe PMC, PMC, ...) or a layer that has no line (e.g. Crossref for a BLR-created work); `content.source_url` is never exposed, a work stored before sightings has empty `layers`, and the work page shows it as "Sources" (hidden when `layers` is empty). Against a manual run on 18080, start Vite with a scratch config whose
proxy targets `http://localhost:18080` on another port (never edit `vite.config.ts` for it).

## Accounts and alerts (M4, `web`)

- `/api/me/**` (session; `GET /api/me`, `PATCH`, `POST /api/me/email`, `DELETE`, `/export`, `/subscriptions`,
  `/subscriptions/{id}/feed-token`, `/hits`), `/api/auth/**` (`POST /link`, `GET /config`, `POST /verify-email`,
  `POST /api/auth/logout`), `/api/unsubscribe` and ORCID under `/oauth2`, `/login`, and `/api/admin/**`. XSRF cookie only on those paths.
  Public reads carry no cache headers; `/api/me/**`, `/api/auth/**`, `/login/**` and `/api/admin/**` send
  `Cache-Control: no-store` (ADR-0006). A `HEAD` is as public as its `GET`. `web` itself
  gzips JSON, feeds and pages of 2 KB or more (`server.compression`): Apache compresses only the files it serves.
- A request body over 64 KB, or 1 MB on `/api/admin/**`, is a 413 before anything parses it (`BodyLimitFilter`), with or
  without a `Content-Length`.
- Follow types (`POST /api/me/subscriptions`, `type`): `TAXON`, `SOURCE`, `NAME`, `TAXGROUP` and `COLLECTION` (target = the collection's slug, as `collection=` takes it; an unknown slug is a 400 `unknown collection <slug>`). A COLLECTION follow matches like a SOURCE follow, by membership of the work's journal (any journal in `collection_source`, public or not) and not by names, with the same options (`newNamesOnly`, `mainSubjectOnly`, `mentionedIn`, `level`, `includeReferences`, `includeAbstractOnly`, defaults as for SOURCE). Deleting a collection deletes its follows.
- Journal registration (M6b Task 9): `POST /api/sources/register` (session and XSRF) with exactly one of `issn`
  (`Issn.normalise`, a bad check digit is a 400), `doi` (≤ 300 characters) or `url` (http(s), a host, no user info,
  ≤ 2000 characters) and an optional `note` (≤ 500); body ≤ 8 KB (413); the 21st within 24 hours is a 429, and so is any
  registration once all users together made `garrulus.registration.daily-cap` (200, env
  `GARRULUS_REGISTRATION_DAILYCAP`) in 24 hours ("paused for today"; not locked, parallel requests may pass it by a
  few); deleting the account deletes the `REGISTERED` signals of its registrations; the same
  input again while one is identifying or identified answers that registration's id. `web` stores the row (`IDENTIFYING`), enqueues
  `IDENTIFY_SOURCE {"registrationId":n}` and answers 202 `{"id":n}`; no outbound call. `GET /api/me/registrations`
  (newest first, 100), `GET`/`DELETE /api/me/registrations/{id}` (another user's is 404; DELETE sets `WITHDRAWN` and
  deletes its `REGISTERED` signal, the source stays). `status` is read from the source's current tier: `COVERED`,
  `CANDIDATE`, `DECLINED`, `CEASED` (plus `IDENTIFYING`, `NOT_IDENTIFIED`, `WITHDRAWN`).
- Taxgroup (works search, `/feeds/taxgroup/`, TAXGROUP follows and hits) counts main-subject names only, with or without `mentionedIn`; a TAXGROUP follow ignores `mainSubjectOnly` (decided 2026-11-24).
- Feeds: `/feeds/{taxon,source,collection,name,taxgroup}/<id>.atom[?mentionedIn=TITLE&mentionedIn=ABSTRACT|BODY][&hasActs=true]` (public; the same part and acts filters as `/api/works`; empty value = anywhere) and `/feeds/s/<token>.atom` (private, per follow). The collection feed `/feeds/collection/<slug>.atom` takes the same options (slug as given; an unknown one is 404; the feed lists the works of all member journals, public or not, as the filter does).
- Collections (spec `docs/archive/specs/2026-12-18-collections-design.md`, `CollectionController`): `GET /api/collections[?kind=CURATED|DOMAIN]` answers `[{slug, kind, domain, title, description, homepage, journals}]` sorted by title, `journals` = the public members (active, FOLLOWED); it lists every CURATED collection and the DOMAIN collections that have at least one public journal (`kind` narrows it, any other value is 400). `GET /api/sources/{id}` carries `collections` (`[{slug, title}]`, by title, empty for none), which the journal page shows as a line. `GET /api/collections/{slug}` adds `journalIds` (the public members, by id) and is 404 for an unknown slug, also for one that differs in case; a DOMAIN collection without public journals answers there with `journals` 0. `collection=<slug>` (`CollectionParam`) filters `/api/works` and its facets, `/api/sources` (public member journals only) and `/api/stats/taxa` (sums `source_taxon_stats.works` over **all** members, with `source` too only that journal if it is a member; with `yearFrom`/`yearTo` a 400, like `source`); an unknown slug as a filter is a 400 `unknown collection <slug>` and a blank one no filter. The works filter expands to all member journals (public or not, as `source=` does not check either), in Elasticsearch through the journal facts (refreshed each minute) and in SQL through `collection_source`. The `/collection/<slug>` link preview (`PagePreviewController`, with `og:url` and canonical; unknown slug: the SPA with 404) needs a `ProxyPassMatch` for `/collection/` in the vhost, like `/source/`.
- Admin: `POST /api/admin/digests/run` with `{"userId":n}` and the admin token sends that user's digest now.
- Dev sign-in: `docker compose --profile mail up -d mailpit` (SMTP 1025, UI http://localhost:8025) and
  `spring.mail.host=localhost`, `spring.mail.port=1025` in `.env`. Vite listens on 127.0.0.1:5173 (it proxies `/api`,
  `/oauth2`, `/login`, `/feeds` with `changeOrigin: false`, so the `Host` header stays; a scratch config may point at
  18080 but keeps 127.0.0.1:5173). For ORCID, open the SPA at `http://127.0.0.1:5173` and set
  `GARRULUS_PUBLIC_URL=http://127.0.0.1:5173`: production ORCID rejects `http://localhost` redirect URIs but accepts
  `http://127.0.0.1:5173/login/oauth2/code/orcid`. ORCID allows one public client per person; Garrulus shares the
  existing client registered for Blixa for now.
