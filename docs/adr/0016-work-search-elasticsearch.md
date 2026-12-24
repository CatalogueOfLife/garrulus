# ADR-0016: Work search on Elasticsearch

Date: 2026-12-14. Status: accepted.

## Context

Design: `docs/archive/specs/2026-12-14-search-elasticsearch-design.md`. Markus, 2026-12-14: "loading a non cached
homepage still takes 20s or more", then "nothing should ever be over 1s and the goal is <100ms". The work search ran in
Postgres: `WorkController.page` ran the list, the count and every facet one after the other, each a scan of `work`
(0.5 to 5 s), and the `mentionedIn` facet aggregated `work_name` per work (10 to 38 s). `FrontPageCounts` hid this only for
the unfiltered and the named list, and only while its figures were warm. Measured on garrulus.app, 2026-12-14, time to
first byte, 1,063,599 listed works (603,856 named):

| Request | Time |
|---|---|
| `/api/works?hasNames=true&limit=20&facet=…` (the SPA's default list, cache cold) | 38.8 s |
| the same, Insects chip / "New names only" chip | 18.0 s / 21.6 s |
| `…&facet=mentionedIn` alone, named works | 38.1 s |
| `/api/works?taxgroup=Plants&mentionedIn=TITLE&limit=20` | 9.5 s |
| `/api/taxa/V2/works?limit=20` | 2.8 s |
| `/api/sources/440` (journal page) | 1.9 s |
| `/feeds/taxgroup/Insects.atom` | 1.4 s |
| `/api/works?source=440&limit=20&facet=year` | 1.3 s |

The index will grow: the snapshot backfill covers 2010 to 2026 so far, 2000 to 2009 has not run, and full text adds names.
The design is sized for 10M listed works and 60M names outside the references (9.5 and 13 times today). Measured the same
day: 5,808,337 `work_name` rows, 4,612,268 outside the references, at most 15,991 names outside the references in one work
(99th percentile 67), `taxon_path` 9.3 entries on average and 21 at most, `work_name` 3,083 MB in Postgres.

## Decision

Elasticsearch, as an index of Garrulus's own on the CoL cluster (the Elasticsearch 9.3 cluster of ChecklistBank). Chosen
by Markus over an in-memory index in `web` (the per-name filters need tens of millions of `work_name` rows) and over
precomputing in Postgres (any other filter stays at 0.5 to 2 s). Behaviour and configuration are in `docs/search.md`
and are not repeated here.

- **Everything public on ES, no Postgres fallback** (Markus). The list with its total and facets, `q`,
  `/api/taxa/{colId}/works`, the journal page's counts and the public feeds are Elasticsearch queries (`WorkSearch`, new
  `search` module); the SQL search and `FrontPageCounts` are deleted. Name search, the taxon tree and the statistics, the
  work detail and the private feeds stay in Postgres. `SearchMapper.workMatches` stays for follow matching, which checks one
  work inside `EVALUATE_HITS`, and as the oracle of `WorkSearchAgreementIT`: the same answers as the SQL were the main goal.
- **One document per listed work**, with the names nested (4.6M nested documents today, about 60M at the target, well below
  the shard limit of 2 billion Lucene documents). No journal fields in the documents: `web` turns a `level`, `subfield`,
  `oa` or `country` filter into the ids of the matching journals at query time, so the nightly level measurement does not
  re-send millions of works. ES returns ids, `web` loads the summaries from Postgres. `_source` is off, the codec is
  `best_compression`, `text` has no norms.
- **Postgres stays the source of truth.** Triggers (V33) queue every changed work in `search_outbox`, so every writer is
  covered; `SearchSync` in the indexer writes them to the live index within seconds and never holds up other work.
- **Rebuild beside the live index, then swap the alias.** `SEARCH_REBUILD` builds a new physical index and moves the alias
  `<prefix>-v<N>` with one call, on demand and, for a new schema version, by itself at the indexer's start. The cluster is
  shared and about 60% full, so Garrulus never holds more than two copies of its index: the live index drops to 0 replicas,
  the new one is built without replicas, and the old one is deleted before the new one gets its replica. A disk check
  against the cluster's low watermark refuses a build that would not fit.
- **The schema version is part of the alias** (`SearchSchema.VERSION`), so `web` always finds the index it was written for.
- **Measured before the deploy:** `SEARCH_SCALE_TEST` writes the works up to 10 copies into a scratch index and times the
  requests of `scripts/search-latency.sh`; after the deploy the script is run against garrulus.app. Targets: p50 under 100 ms,
  every request under 1 s.

## Consequences

- **No fallback.** When Elasticsearch is down, or `web` finds no index of its version, search answers 503 (a feed answers 503
  without a body) and the SPA shows its error state. The `ELASTICSEARCH` service on the Status page shows the search sync's view (only `SearchSync` reports to the register).
  Elasticsearch is now a second store to keep in step and a service to depend on.
- **At most two copies.** While a build runs the live index has one copy, so a node lost then takes part of the index away
  until the build is done: the trade ChecklistBank makes too. The new index has one replica again after the swap.
- **Schema bumps deploy in two steps.** A commit that changes `SearchSchema.VERSION` says "search schema vN: deploy the
  indexer first" and goes out as `TARGET=indexer` first (it builds `v<N>` while the old `web` keeps searching the frozen
  `v<N-1>`), then `TARGET=web` once `GET /api/admin/search` shows `v<N>` live. The indexer deletes the old version ten
  minutes after the last old `web` has gone. A deploy that keeps the version is `TARGET=all` as before. The first deploy is
  step 1 and step 2 as well. A bump deployed with `TARGET=all` costs search (503) until the build is live, nothing worse.
- **The sync must keep up.** An XR switch, `REPROCESS_NAMES {"all":true}` and `RESCORE_SALIENCE {"all":true}` touch most of the
  index; at 10M works at least 3,000 works a second are needed (under an hour). The admin Index tab shows the outbox lag.
  The sync sends one bulk at a time; if the scale test's write rate (documents a second, Elasticsearch only) or the lag after
  such an event says that is too slow, sending bulks in parallel is the next step. The levers for a slow query are, in order: more
  shards, a `size: 0` request for the aggregations in the same `_msearch`, a longer refresh interval.
- **V34 comes later**, with Markus's go-ahead and after the new `web` is out: it drops `work.fts` with its index and the
  work list and language indexes only the SQL search used, each after checking that nothing else reads it. V33 leaves them
  because the old `web` still reads them; `workMatches` still has a `q` clause on `fts`, which has to go first.
- Known limits: a work with more than 100,000 names outside the references is refused by ES (logged, listed on the admin
  page); `q` has no relevance ranking, as before it is sorted by the list date; a long write transaction delays the sync by
  its length; name search (1.0 s) is still Postgres and a follow-up of its own (done 2026-12-24,
  still in Postgres: V43 and `docs/public-api.md`).
