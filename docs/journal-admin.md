# Journal admin endpoints

Listing, editing, adding and merging journals.

- `GET /api/admin/sources?tier=&active=&q=&origin=&country=&publicationStatus=&dormant=&registered=&proposal=&level=&revival=&missingRoute=&homepage=&collection=&minScore=&sort=&limit=&offset=`
  lists sources as `{"total":n,"items":[…]}` (limit at most 500,
  default 100; `sort` is `score` (default for `tier=CANDIDATE`; candidate score, unscored last), `title`, `id` (the default
  otherwise), `works` (the works Garrulus holds, most first; counted for every journal of the filter) or `acts` (the act
  share the level was measured from, highest first, unmeasured last); `registered=true` keeps the journals a user asked
  for (origin `REGISTERED`, or a registration that is not withdrawn), `false` the others; `q`
  finds a title containing it, an ISSN or ISSN-L with or without the hyphen, or an OpenAlex id, also as a URL, and (M6d phase 4) a web address (`http(s)://…` or one bare token with a dot,
  `SiteQuery`) finds the journals whose homepage or a route's `url`/`base`/`site` it names (scheme, `www.`, case, trailing slash
  ignored; the host alone finds every journal on it, a path finds the journal at or above it); the
  Journals page searches every tier when `q` is set and no tier is chosen; `missingRoute=<layer>` (one of the route layers, else 400) keeps
  the journals without a PENDING, VERIFIED or ACTIVE route of that layer, a BROKEN or PAUSED one counting as missing, and
  `homepage=true|false` those with or without a homepage: the page's "Without a working route" and "Has a homepage"). An item
  carries origin, country, candidate score, the origins of its signals, its newest sample, its routes by status, the
  number of registrations, the number of works Garrulus holds of it (`works`), its level with the figures it was measured from, and the proposals, which are shown and never
  applied: `proposal` (from the level, ADR-0009 amendment 2026-12-13: a candidate measured `TAXONOMIC`, `SPECIES` or `BROAD`
  gets `FOLLOW`, a candidate measured `NONE` `EXCLUDE`, a followed journal measured `NONE` `UNFOLLOW` (the admin chooses
  candidate or excluded; and `CEASE`, which comes first: an ACTIVE journal whose ZOBODAT series (`zobodat_series`) all end before
  `garrulus.first-year`, found by `ZOBODAT_SERIES` (`docs/journal-registry.md`, "ZOBODAT series"), for the admin to cease with
  `publicationStatus`); an excluded, an unmeasured or a followed journal above `NONE` has none; `proposal=true|false` (also
  1/0, yes/no, on/off; blank is none) or one value of `FOLLOW`, `EXCLUDE`, `UNFOLLOW`, `CEASE` (any case), else 400) and `level=` (one
  of `TAXONOMIC`, `SPECIES`, `BROAD`, `NONE`, `UNMEASURED`, any case, else 400; also a key of the bulk filter), `minScore=` (0 to 1, else
  400; also a key of the bulk filter: the journals with at least that candidate score, so none without a score; the page's "Minimum score"). Items and the
  detail carry `level`, `levelSetBy`, `levelBasis`, `levelWorks`, `speciesPerWork`, `actShare` and `levelMeasuredAt`, the
  sample view `speciesPerArticle`. `GET /api/admin/sources/sample-stats` is the calibration:
  `{"tiers":[{tier,journals,sampled,p10..p90,withActs,levels:{TAXONOMIC,SPECIES,BROAD,NONE,UNMEASURED}}],"proposals":{FOLLOW,EXCLUDE,UNFOLLOW,CEASE}}`
  for FOLLOWED and CANDIDATE: `sampled` = journals whose newest sample has `species_per_article` and at least
  `garrulus.levels.min-articles` articles, the percentiles are of species-level names per article of those samples, `withActs`
  counts them at `taxonomic-act-share`; no thresholds in the answer. The Journals page has "Level" and "Proposal" filters, a
  Level column, per-row sample titles, the "Sample calibration" table per follow state and ticked rows with "Follow", "Make
  candidate" and "Exclude": one PATCH each after a
  confirmation; with no row ticked the same buttons act on all journals of the filter, every page: `POST
  /api/admin/sources/bulk-tier` `{"filter":{<the list's query parameters as strings, no sort or paging>},"tier","expected"}`
  (`tier` `FOLLOWED`, `CANDIDATE` or `EXCLUDED`, else 400)
  sets the tier on each in a transaction of its own as the PATCH does (onboarding, route verification, feed discovery),
  skips those already at it and answers `{"changed","unchanged","failed":[{id,title,error}]}`; 409 `{"total"}` and nothing
  changed when the filter no longer holds `expected` journals, 400 for an unknown filter key or tier, more than 5000 or no
  `expected`), `dormant` (the coverage check's proposal) and `revival` (a CEASED journal with dated signs of life: a BLR `lastSeen` or a REGISTERED
  signal newer than the status change; an EXCLUDED one: a REGISTERED signal of the last 90 days; a signal's `last_seen`
  and PKP records are no evidence).
- `GET /api/admin/sources/{id}` is the detail: signals (a `REGISTERED` one with the user's note and display name),
  samples, routes, registrations, disciplines with who set them, raw classifications, status and dormancy evidence.
- `PATCH /api/admin/sources/{id}` with any of `tier` (`FOLLOWED`, `CANDIDATE`, `EXCLUDED`), `level`, `releaseLevel` (see journal-levels.md), `active`, `publicationStatus` (+ `ceasedReason`, `lastIssueYear`,
  `continuedBy`), `dismissDormant`, `disciplines` (codes of the vocabulary, not retired; sets them as ADMIN),
  `releaseDisciplines` (back to the derivation) or `title` (whitespace collapsed, at most 500 code points; written with
  `source.title_set_by` ADMIN, which the monthly seeding's `upsertSeed` then keeps). `homepage` (a public http(s) URL, the route URL rule, at most 2000
  characters; JSON null or "" empties it; written with `source.homepage_set_by` ADMIN, which the seeding and `IDENTIFY_SOURCE` keep: OpenAlex's
  `homepage_url` in full, then DOAJ's, fill only an unset one). `addIssns` (valid ISSNs; one another journal holds is a 409 `{sourceId,title}`, one this
  journal holds is skipped; a new one queues `IDENTIFY_SOURCE {"sourceId":n}` in the same transaction) and `removeIssns` (as stored, no
  validation; the ISSN-L goes with it; nothing is queued). Admin ISSN edits are kept (V15 `issns_added_by_admin` / `issns_removed_by_admin`): the
  seeding (`upsertSeed`), every identity write (`updateIdentity`: identification, registry widening, folds) and a fold write
  `(incoming + kept + added) - removed` and never an ISSN-L that was removed; a fold carries both lists (and the homepage, an admin's winning) to the
  survivor, the loser's removals without the ISSNs the survivor holds (ISSN or ISSN-L). A promotion to FOLLOWED of an active, not yet onboarded source
  enqueues its onboarding (`ONBOARD_SOURCE`; for a journal without an OpenAlex id and without a PENDING, VERIFIED or ACTIVE
  route that is a 120-day Crossref `ONBOARDING` pass, key `onboard-crossref:<id>`, whose last page onboards it) and
  verifies its PENDING routes. When `VERIFY_ROUTE` marks the last PENDING/VERIFIED/ACTIVE route of such a followed,
  not yet onboarded journal BROKEN, it enqueues `ONBOARD_SOURCE` again at once. The PATCH runs in one transaction: with
  `addIssns`/`removeIssns` it first takes the indexer's identity locks (`IssnLinkMapper.lockIdentity`), then the row lock;
  otherwise the row lock comes first. A concurrent fold waits and then finds it promoted; a fold's second identity-lock
  round can still deadlock with an ISSN edit, and a PATCH that loses (40P01) answers 500. 404 for an unknown id, 400 for a bad value or no recognised field.
- Homepages (2026-12-12): `FILL_HOMEPAGES` (`{"afterId":0,"batch":200}`, batch at most 1000, admin only; continues per batch
  at its own priority, key `fill-homepages:<last id>`) fills the homepage of every journal of any tier and state that has
  none and none an admin set or emptied: OpenAlex's `homepage_url` by the journal's own OpenAlex id (50 per list call,
  budget), else Wikidata's official website (P856) of the item holding one of its ISSNs (50 journals per SPARQL query; a
  journal with two items or an item of two journals gives none; an encoded query such as `.php%3Fid%3D2` is decoded), else
  its routes without a request (`RouteHomepage`: Magtech `site`, HTML `base` or the adapter's default, the journal of an
  OJS OAI base `…/index.php/<j>/oai` or OJS feed `…/index.php/<j>/gateway/plugin/…`; not BROKEN routes, not OJS's `index`).
  The monthly Wikidata journal lookup (`LINK_SOURCE`) also writes P856 as the homepage of a journal without one. Both
  write through `setHomepageIfUnset`, never over an admin's. Queue it with `"priority":"BACKGROUND"`.
- `POST /api/admin/sources/{id}/sample` (202) queues `SAMPLE_SOURCE` with `"force":true`, key
  `sample:<id>:manual:<yyyy-mm-dd>` (a candidate or followed journal; the indexer skips EXCLUDED and CEASED ones).
- Merging journals (2026-12-11, ADR-0009 amendment, V18 `source_redirect`): `POST /api/admin/sources/{id}/merge` with `{"into":n}`
  makes `{id}` vanish into `n` (202 `{"id"}` = the task `MERGE_SOURCE {"from","into"}`, LIVE, key `merge-source:<from>`). 400 for a
  missing `into` or `into` = `{id}`; 404 for an unknown journal, and `{"mergedInto":n}` for one already merged (`from` or `into`);
  409 `{"error","into","taskId"}` when a
  merge of `{id}` is queued with another target ("a merge of this journal is already queued", `into` = that queued target) or the target is
  itself queued to be merged away ("the target journal is already queued to be merged away", `into` = the target's own queued target);
  an identical repeat is 202 with the same task id (`TaskQueue.live`). The reverse order (A to B queued, then B to C) is accepted: if B
  to C runs first, A to B follows the redirect and merges A into C. Two concurrent POSTs with different targets can both answer 202 with
  the first task's id (a seconds-wide race, known). `GET /api/admin/sources/duplicates` lists groups of two or more journals with one
  `JournalTitleKey` as `[{"titleKey","sources":[{id,title,tier,publicationStatus,issns,openalexId,homepage,works}]}]`
  (groups in which every pair of journals is marked "not duplicates" are left out; `?dismissed=true` lists exactly those; `?title=` ignores
  the marks; works counted only for the grouped ids; the Journals page's "Possible duplicates", Keep radio per group and a "Merge <removed> into
  <kept>" button per other row, "Not duplicates" per group (marks every pair of it), "Show dismissed" with "Undo");
  `POST /api/admin/sources/duplicates/dismiss` and `/undismiss` `{"ids":[…]}` (2 to 20 existing ids, 204; 400 for a bad list, 404 for an
  unknown id; `source_distinct`, V19, a<b pairs) mark or unmark every pair of them; a journal that joins the group (a new pair is unmarked)
  brings it back. `?title=` gives the group of that title (at most one, which may hold a single journal; `[]` for none; 400 for a title without a
  letter) and warns both add forms (ISSN and ISSN-less) on title blur (it never refuses); `POST /api/admin/sources` with an ISSN answers 202
  `{"id","similar":[{id,title,tier}]}` (any journal with the same `JournalTitleKey`, nothing refused) and the form says "Queued. Journals with the
  same title: …" (the add is only queued; the list is read before the task is queued, so the journal never names itself). The journal page has "Merge or successor" (one journal picker; "Continued by…", "Change successor…" once ceased, is the
  other button: one PATCH marks this journal CEASED with `TITLE_CHANGE` or `MERGED`, the last issue year, `continuedBy` and
  `removeIssns` for the ISSNs both hold (ticked by default), and a second PATCH gives an active, unfollowed successor the
  old tier when asked; both journals stay. Its "Merge…" button)
  (target by id or search, in a labelled radio group; a numeric search that finds nothing says so; a confirmation naming both journals
  with tier, status, ISSNs, OpenAlex id, works ("counting…", "unknown" on a failed read) and routes, "This cannot be undone", a swap
  button, and two warnings that never block: the removed journal has an OpenAlex id the kept one lacks, or ISSNs while the kept one has none at all ("usually
  keep the journal with identifiers"; print/online pairs do not warn), and the removed journal is followed while the kept one is not followed, inactive or CEASED ("will
  not be harvested or shown publicly, "Promote it first" for a tier that is not followed, "Activate it or change its status first" for an inactive or CEASED one)); the admin detail of a merged id is 404 `{"mergedInto"}` and the page says
  where it went. A malformed payload (no `from` or `into`) fails like any error (attempts, DEAD); only a journal that is gone ends DONE.
  - The task (`MergeSourceHandler`, `registry/`): `IdentityLocks` of both journals' keys (ISSNs, ISSN-L, OpenAlex id), row locks in id
    order (the keys include each journal's OpenAlex aliases), re-read, a second lock round for keys that changed meanwhile; then `moveWorks` (only moved, **no work deduplication**: two
    copies of one article stay two works), `SourceFold.moveAll` (signals, lookup identifiers, journal languages, `carryAdminData`,
    `moveToHolder`: routes, raw classifications, samples, registrations, coverage, sightings, follows deduplicated per user,
    `continued_by`, and redirects pointing at the loser; a route, raw classification (per scheme) or coverage row the survivor has an
    equal one of is dropped, not moved; a private feed token of the removed follow of a user who follows both is kept on the survivor's
    follow when that has none, `SourceMapper.keepFeedTokens`), `carryHarvestState` (`onboarded_at` and `crossref_history_at`: the survivor's,
    else the loser's; `last_harvested` the later), `addRedirect` (before the delete: `to_id` cascades), `deleteMerged`, and only then
    `SourceFold.fillIdentity` (`updateIdentity`: OpenAlex id, ISSNs, ISSN-L, publisher, country, host only where the survivor lacks them;
    the delete comes first because `openalex_id` is unique; ISSNs the survivor's admin removed never come back). The survivor keeps its
    title, tier, status, disciplines and curation. In the same transaction (the queue writes the same database, so a crash after the commit cannot lose them
    and a rollback leaves none): `VERIFY_ROUTE` for the PENDING routes of a followed survivor, `IDENTIFY_SOURCE` when it gained an ISSN,
    `ONBOARD_SOURCE` (key `onboard:<into>`, BACKFILL) when it is followed, active, not CEASED and still not onboarded. When `into` is
    gone but has a redirect (it was merged away since the task was queued), the merge goes into that survivor and every refusal runs
    against it (from equal to it: DONE with an INFO). Refusals end DONE (WARN/INFO, nothing changed): `from` or
    `into` gone (without a redirect), equal ids.
    A lost deadlock (40P01, also at the second lock round or after the works moved: all rolled back) defers one minute without an
    attempt. The automatic fold (`SourceFold.foldPair`) shares `moveAll`/`fillIdentity`, also repoints `source_redirect` and
    now writes a redirect from the folded candidate to the survivor (so its id resolves and gets `mergedInto`), and its INFO line counts
    signals, identifiers and other rows.
  - OpenAlex aliases (2026-12-11, V19 `source_openalex_alias`: `openalex_id` PK → `source_id`, cascade): a merge of journals that both have an
    OpenAlex id is allowed (no 409, no refusal); the removed id becomes an alias of the kept journal, and the removed journal's aliases and
    "not duplicates" marks (`source_distinct`, moved to the kept one; the automatic fold moves them too but still never merges two OpenAlex ids)
    go with it. When the kept journal is followed (active, not CEASED) and onboarded, `ONBOARD_SOURCE {"sourceId","alias":"S…"}`
    (BACKFILL, key `onboard-alias:<alias OpenAlex id>`, plus `:<pos>` on continuations; in the merge transaction) reads the alias's last 120 days, filed under the kept journal,
    without touching `onboarded_at`; when both had ids and the kept journal was not onboarded, `onboarded_at` is not taken from the removed
    one, and its normal onboarding reads `<id>|<aliases>`, frozen in the continuation payload (`"ids":[…]`, carried by every continuation, budget deferral
    and outage retry, so a merge landing mid-pagination never changes the filter under a cursor); at its last page the pass queues an alias pass
    (`onboard-alias:<alias>`) for any alias that came meanwhile and was not in the frozen list; it marks the journal onboarded first and reads the aliases after, so a merge overlapping the last page either sees it onboarded and queues the alias pass itself or has committed its alias before the read (one key, one pass). An OpenAlex id is never both an alias and a `source.openalex_id` (no trigger:
    writers find the holder through `SourceMapper.findByOpenalexId`, which also finds by alias). Aliases count wherever an OpenAlex source id
    maps to a journal or fetches its works: the live and sweep harvest (a batch holds 50 ids, own plus aliases, a journal never split; a
    resumed batch maps stored ids through aliases), onboarding, snapshot backfill, the Crossref harvest's OpenAlex lookup and the re-check
    (`OpenalexSourceIds`); the registry, seeding and identification treat an alias as the kept journal (seeding an alias writes only a
    `SEED_TOPIC` signal with `signal_key` = the alias id; `ADD_SOURCE` of an alias acts on the kept journal; identification takes an answer
    equal to the journal's own alias as its own); the seeding tiers a journal that has aliases from the sum of its own id's and its aliases'
    taxonomy, broad and total counts of the run (an id the run did not see counts 0, a kept journal the run did not see itself is tiered too, but gets no zero-count signal of its own; sums
    are made before any tiering, so the order of the OpenAlex pages does not matter; an admin-set tier is untouched), while the signals stay
    separate. The merge, fold partners, identification, adoption and `ADD_SOURCE` lock a journal's aliases with it (`IdentityLocks.lock(issns,
    openalexIds)`); the invariant rests on the `oa:<id>` lock every writer of an OpenAlex id takes. Not in sampling, `LINK_SOURCE`, the Europe PMC probe, route checks or layer health. Admin only: the source
    detail has `aliases`, admin `q` finds an alias, the journal page shows "OpenAlex aliases", the merge dialog notes that the removed id
    becomes an alias; no public API change.
  - Tasks that name a removed journal end DONE with an INFO instead of DEAD: `ONBOARD_SOURCE`, `ROUTE_BACKFILL`, `IDENTIFY_SOURCE`,
    `SAMPLE_SOURCE`, `LINK_SOURCE`, `DISCOVER_FEEDS`, `PROBE_EUROPEPMC`, `VERIFY_ROUTE` (a route the merge dropped as a duplicate; logs a WARN)
    and every layer `HARVEST_*` job (`LayerHarvestHandler.goneJob`: gone ids are dropped from `sourceIds`; a job with a route runs for
    that route, which keeps its id, under the survivor; a journal-only job whose ids are all gone, or whose route is gone, ends DONE and
    closes the `harvest_run` its earlier pages started, as does a continuation that finds its journal ceased); `HARVEST_OPENALEX` and
    `HARVEST_CROSSREF` name no journal and are unaffected. `GoneSource` words the log line ("source n is gone (merged into m)") for
    onboarding, route backfill and the layer jobs only.
  - Known limits: a merge cannot be undone; duplicate works stay (see above); the survivor's source stats (categorisation, languages)
    are stale until the nightly `REBUILD_STATS`; the Crossref history of ISSNs gained by the merge is not read unless
    `ROUTE_BACKFILL {"force":true}`; `PATCH /api/admin/sources/{id}` and the admin `discover-feeds`, `sample` and routes endpoints (DELETE included) answer a plain 404 (no `mergedInto`) for a merged id.
- `POST /api/admin/sources/{id}/discover-feeds` (202) queues `DISCOVER_FEEDS` for the journal ("Discover now", see Feed
  discovery); the source detail carries `feedDiscovery` (`runAt`, `outcome`, `candidates`). The lookups endpoints are
  in feeds.md, "Site lookup".
- `GET /api/admin/registrations?state=&limit=&offset=`: what users registered, newest first, with the source's current
  tier and publication status. `GET /api/admin/layers?days=28` (1 to 90): daily layer health, 28-day contribution (in
  total and by country) and the 200 coverage rows with most misses.
- `POST /api/admin/sources` with `{"openalexId":"S123","tier":"FOLLOWED"}` enqueues `ADD_SOURCE` (202). A journal OpenAlex
  does not have: `{"issn":"0253-116X","title":"…","tier":"FOLLOWED|CANDIDATE"}` (valid ISSN, title required; key
  `add-source:issn:<issn>`); a journal that already holds the ISSN is a 409 `{"sourceId","title"}` and nothing is
  queued. The indexer offers it to the `CandidateRegistry` (origin and signal `MANUAL`, key `admin`; a new journal gets
  `IDENTIFY_SOURCE`), in the same transaction writes the admin's tier and, for a journal it created or one whose title
  is still an ISSN, the admin's title; FOLLOWED then onboards as a promotion does (a route, else the Crossref pass).
  A journal with neither ISSN nor OpenAlex id (M6d): `{"title","homepage","tier","route":{"layer","config"}|null}` (title and a public
  http(s) homepage required; the route is checked as `POST /api/admin/sources/{id}/routes` does, `RouteConfigCheck.routeProblem`); a
  journal with the same `JournalTitleKey` and homepage host (lower case, `www.` ignored) is a 409 `{"sourceId","title"}`, else key
  `add-source:site:<host>:<12 hex of sha1(title key)>`. The handler inserts it directly (`SourceMapper.insertManual`: origin MANUAL,
  title, homepage and tier set by ADMIN, a MANUAL signal `admin`; the registry needs a key, so it is bypassed; a duplicate found
  again in the transaction is only logged), stores the route PENDING (origin ADMIN) and, for FOLLOWED, verifies it; no
  `IDENTIFY_SOURCE`, no Crossref pass: the route's onboarding pass onboards the journal. The Journals page has the form ("Add a journal"); a journal's page renames it ("Rename").

## Collections

Spec: `docs/archive/specs/2026-12-18-collections-design.md`. Admin access as everywhere here (`X-Admin-Token` or an
admin session). The public side is `GET /api/collections` (`docs/public-api.md`).

- `GET /api/admin/sources?collection=<slug>` lists the member journals of a collection, public or not, with the other filters
  (AND); an unknown slug is a 400. `collection` is also a key of the bulk `filter`.
- `GET /api/admin/collections?kind=` lists `{slug, kind, domain, title, description, homepage, titleSetByAdmin, journals}`
  (`journals` = public members; every collection is listed, also a DOMAIN one without public journals). `GET
  /api/admin/collections/{slug}` adds `journalIds` (all members), `rules` and `exclusions`; 404 for an unknown slug.
  `GET /api/admin/sources/{id}` carries `collections`: `[{slug, title, kind, origin}]` (sorted by title; `origin` ADMIN, RULE, DOMAIN
  or ZOBODAT), which the journal page lists with add and remove.
- `POST /api/admin/collections` `{slug, title, description?, homepage?}` creates a CURATED collection (201 with the detail).
  The slug is `[a-z0-9]+(-[a-z0-9]+)*`, at most 40 (else 400) and fixed for good; a slug any collection has (a DOMAIN
  collection's too) is a 409. `homepage` is a link only (never fetched): an http(s) URL. `PATCH
  /api/admin/collections/{slug}` changes `title`, `description` and `homepage` (a missing field stays, null or blank empties
  description and homepage; anything else is a 400). On a DOMAIN collection only title and description (a homepage is a 400),
  and `titleSetByAdmin` becomes true, so the nightly rebuild keeps them. `DELETE` removes the collection with members,
  rules, exclusions and follows (204); a DOMAIN collection and the collection `zobodat` are a 409 (the rebuild or the
  ZOBODAT job would make them again, without the exclusions), and the Collections page shows their Delete disabled with
  the reason.
- `PUT /api/admin/collections/{slug}/rules` `["springer.com", ...]` replaces the rule domains of a CURATED collection (409
  for a DOMAIN one): each is trimmed, lower-cased, a leading `www.` dropped, checked as a host name of at least two labels
  (else 400) and de-duplicated. It queues `REBUILD_COLLECTIONS` `{}` at BACKGROUND (the handler is the indexer's
  collections rebuild; until it exists the task waits), key `collections:rebuild:<UTC date>`, so a second save the same day
  while that task is QUEUED queues nothing more. While the day's rebuild is RUNNING (it has read the rules already) the new
  task goes under `…:next` (then `:next2`, ...), so every save is followed by a rebuild that starts after it. `POST /api/admin/collections/rebuild` queues the same task (202 `{id}`).
- `POST/DELETE /api/admin/collections/{slug}/members/{sourceId}` add or remove one journal (204); 409 on a DOMAIN collection
  (its members follow the journals' websites), 404 for an unknown collection or journal, and for a DELETE of a journal that
  is no member. An added journal is an `ADMIN` member and its exclusion is lifted; adding one the rule or the ZOBODAT job
  put there makes it an `ADMIN` member, so neither takes it away again. Removing an `ADMIN` member only removes
  it; removing a `RULE` or `ZOBODAT` member also records an exclusion, so the rule or the ZOBODAT job never adds it again.
  A merge or fold moves the removed journal's memberships to the survivor (not into a collection that excludes the
  survivor) and its exclusions too (not where the survivor is a member), so an admin's removal outlives the merge.
- `POST /api/admin/sources/bulk-collection` `{collection, action: "ADD"|"REMOVE", ids:[…]}` or `{…, filter:{…}, expected}`
  (the journal list's filter as for `bulk-tier`: 409 `{"total"}` when it no longer holds `expected`, at most 5000) does the
  same for many journals and answers `{"changed","unchanged","failed":[{id,error}]}`. 404 for an unknown collection, 409 for
  a DOMAIN one, 400 for another action, both or neither of `ids` and `filter`, or an unknown filter key.

ZOBODAT series (V36, `docs/journal-registry.md` "ZOBODAT series", ADR-0017):

- `GET /api/admin/sources/{id}` carries `zobodatSeries`: the series mapped to the journal, `[{seriesId, title, url, sourceId, volumes,
  years, newestYear, oldestYear, outcome, ceaseProposed, readAt, error}]` (`url` is the series page on zobodat.at, a link for
  the admin that nothing fetches; `years` the distinct volume years read, newest first; `outcome` how the journal was found,
  `error` why the last read failed). The journal page lists them in a "ZOBODAT" section (absent for a journal without a series).
- `PUT /api/admin/sources/{id}/zobodat-series` `{seriesId, action: "MOVE"|"DETACH"|"RESET", targetId?}` changes the mapping of a series
  that is mapped to journal `{id}` and answers the series after the change (200; admin only like the rest). The decision is a
  **pin** (`zobodat_series.admin_set`, shown as `adminSet`): the weekly `ZOBODAT_SERIES` job never maps the series again (not
  by ISSN, title or as a new journal). `MOVE` re-points the series to `targetId` (an existing journal other than `{id}`, else
  400) and moves the series' route (`{"adapter":"zobodat","series":N}`, with its status and harvest state) and the ZOBODAT
  collection membership along: the target joins the collection `zobodat` (an exclusion of it is lifted), the journal the
  series left leaves it without an exclusion, unless another series is still mapped to it; a duplicate route the target has
  already stays and the one of the old journal is deleted. The job goes on reading the moved series and its route. `DETACH`
  clears the mapping (`source_id` and `outcome` null), **pauses the series' route** on the journal (`PAUSED`, `last_error` "the
  series was detached by an admin"; nothing harvests it, `PATCH /api/admin/routes/{id}` can set it `ACTIVE`) and removes the
  journal from the collection with an exclusion, as an admin removal does (again unless another series is still mapped to
  it). The job neither maps nor reads a detached series (no journal, route or collection membership is made). `RESET` clears the
  pin and nothing else: the next weekly read maps the series by its rules again (a detached one is accepted from any journal's
  endpoint, since it has none; a paused route stays paused until an admin sets it active). Nothing deletes a journal or a
  work, and works already stored stay with their journal. 400 for a missing or unknown `action`, `seriesId` or `targetId`, or
  a target that is the journal itself; 404 for an unknown journal (a merged one with `mergedInto`) or series; 409 for a series
  mapped to another journal. The journal page's "ZOBODAT" section has Move (by journal id), Detach and, for a pinned series,
  Release, each asking first.

The admin pages: "Collections" in the admin menu (`/admin/collections`: the table with create, edit, delete and "Rebuild domain
collections"; "Members" opens one collection, `?open=<slug>`, with its rules, exclusions and members, add and remove for a
CURATED one only). The Journals page has a Collection filter, bulk "Add to collection…" / "Remove from collection…" (the ticked
journals, else every journal of the filter) and a Status filter that shows **Active** by default (no `status` in the address
sends `publicationStatus=ACTIVE`; `status=any` sends none; a search `q`, "Revival proposals only" or a collection turn the
default off).
