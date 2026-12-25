# Names, matching and lifecycle

Finding and matching names, the XR switch, backfill, reprocessing, identifier lookups, languages and salience (ADR-0005, ADR-0007, ADR-0010).

## Species-epithet rule (finder)

Outside italics, a common word of the document's language (English for an unknown language or one without a list) or a
method word (`TermWords`: data, records, serum, doi, PCR, ...) right after a genus is no species epithet: "Scopus data"
is the genus Scopus. The pair is kept when COL knows it or when an act marker follows the word: any marker right after it
("Xus alba sp. nov."), or a new-name marker (sp., gen., comb., nom., stat. nov. and the like) within 40 code points after
an optional comma and an authorship ("Xus alba Smith, sp. nov.", "Xus alba (Smith) Jones, comb. nov."); the authorship
holds no ordinary lower-case word, only capitalised words, initials, years, punctuation, brackets, "&" and its
connectors (et al., ex, in, f., and, the name particles). It does not start with a full stop, no full stop ends a sentence
inside it (one after an initial, "f." or "al." does not), and its parentheses close before the marker: "Scopus data. Two
new species are described." and "Scopus data (Xenus gen. nov.)" keep no pair. It is also kept when the same pair is italic or followed by
such a marker elsewhere in the document (a new species COL cannot know yet). After an abbreviated
genus only a method word ends the name ("S. doi" is dropped, "C. alba" stays). The dictionary generator, SHAPE and the
`EpithetGuard` (gnfinder's spans) apply it; a gnfinder pair cut to its genus loses its `oddsLog10`. Italic and
publisher-tagged names never pass through it. `speciesEpithetRule: false` in the pipeline config switches it off
(`SpeciesEpithetRule`).

Two rules of the name grammar (`NameShape`) have no switch. An abbreviated genus never starts right after a letter or a
digit, so the page range "293S–301S. aureus" is no "S. aureus"; the dictionary and SHAPE generators skip it and the
`EpithetGuard` drops a gnfinder candidate that starts so. An author particle (de, van, von, der, den, di, da, du, le, la,
del, zu, ter) is never an epithet, even when COL has it as one: "Sousa da Silva, A. W." has the genus Sousa, and the guard
cuts gnfinder's "Sousa da" to "Sousa" as for a rejected species epithet.

## Abbreviation expansion (finder)

An abbreviated genus ("S. aureus") is expanded from a full genus found elsewhere in the document (`AbbreviationExpander`).
A binomial or trinomial is always a source. A lone genus is one only if it is italic or publisher-tagged, if COL knows its
pair with the abbreviation's epithet ("S. chinensis" after a lone Sousa: Sousa chinensis), or if a new-name act marker
follows the abbreviation, read as for the species-epithet rule ("C. newi Smith, sp. nov."). gnfinder alone is not enough:
it takes the database "Scopus" and the surname "Sousa" for genera ("Scopus aureus", "Sousa cerevisiae"). An infrageneric
name counts as a lone genus: in "Garcinia section Discostigma" the rank word is no epithet.

The choice: first the sources with the same epithet, the document's own combination written in full ("C. penglai" takes
"Cantopotamon penglai" even when COL only knows Candidiopotamon penglai). Without one, the genera whose pair COL knows go
first: "S. chinensis" takes Sousa, not the Scopus of "Scopus umbretta". Then binomials, then lone genera. Within that,
the nearest preceding source, else the first following one; two genera in the abbreviation's block before it leave it
unexpanded, unless COL knows the pair of exactly one of them ("M. jeffersonii" after Megatherium jeffersonii and Megalonyx
jeffersonii takes Megalonyx).

When the judge rejects the source, the expansion is undone, in accepted and rejected mentions (`includeRejected`) alike:
the mention keeps the abbreviated name and canonical form, with no `expandedFrom` hint. It stays when another accepted
name of the document, not itself an expansion, has the same genus ("Sousa chinensis" elsewhere); it then has no
`expandedFrom` hint either. Expansions do not vouch for each other.

## Matching and index

- `indexer` matching and index (ADR-0005):
  - `GARRULUS_CLB_BASE_URL` (`https://api.checklistbank.org`): the XR (`GET /dataset/3LXR`) and name matching, not
    throttled. A CLB outage defers `MATCH_NAMES`/`XR_CHECK` 30 minutes without using an attempt; once the service register
    holds CLB down, they wait until it is up (`docs/services.md`, "Tasks"). When
    a single match call fails (after the HTTP retries, or with a 4xx), the same match endpoint and release are probed
    with `Animalia`/kingdom: probe ok → the name is at fault, placed `NONE` (not cached, WARN) and the work goes on;
    probe fails retryably → outage; probe 4xx → ordinary failure (attempts, `DEAD`). More than 3 names at fault in one
    task → the whole task is deferred as an outage and nothing is written.
  - A task deferred by an outage that was first enqueued more than 24 hours ago is logged as a WARN on every deferral.
  - `GARRULUS_SPOOL_MAX_AGE` (14d) bounds the spool; it is purged daily at 05:30 UTC.

- Layer health (`garrulus.coverage.*`, properties and `GARRULUS_COVERAGE_*`, start values to tune after a month):
  `fail-days` 2 (failed run days), `zero-fail-days` 3 (zero-yield days, counted only on days with a DONE run whose
  expected yield, the median of that weekday over 8 weeks, is at least `zero-yield-min-expected` 3.0; quiet days are
  transparent, a day without a DONE run breaks the streak), `yield-min-median` 14 (the 7-day yield ratio rule applies
  from this weekly median), `yield-ratio` 0.5, `miss-share` 0.30, `miss-baseline` 0.10. `garrulus.public-url`
  (`GARRULUS_PUBLIC_URL`, `http://localhost:5173`) is the link base of admin notices. A layer turning FAILING, still
  FAILING after 7 days and OK again after failing writes an `admin_notice`; `garrulus.layers.oai.max-long-restarts`
  (3): an ONBOARDING/BACKFILL OAI pass restarts a day later at most that many times after losing its resumption token
  again, the next loss makes the route BROKEN and writes a `ROUTE_RESTART_CAP` notice (the count resets on the route's
  last page and on a passing `VERIFY_ROUTE`).
- `GARRULUS_STATS_CRON` (`0 30 4 * * *`): nightly `REBUILD_STATS` (ubiquity, taxon stats) at `LIVE` priority. The five
  public tables (`taxon_stats`, `taxon_language_stats`, `language_stats`, `taxon_node`, `source_taxon_stats`) are computed
  into unlogged staging tables (`…_stage`, V42) without an open transaction, then published in one short transaction that
  writes only the rows that changed, so a reader never sees one rebuilt and another not. The task
  then enqueues `CATEGORISE_SOURCES` (taxonomic focus, disciplines and the journal levels, see journal-levels.md). `XR_CHECK` runs daily at `0 0 6 * * *`. Neither is behind the harvest switch.

## Lifecycle and backfill

- `indexer` lifecycle and backfill (ADR-0007):
  - `GARRULUS_CLB_MATCH_PARALLELISM` (8): parallel CLB match calls inside one `XR_PREMATCH` task.
  - `garrulus.xr.max-lost-share` (0.05, property only): the XR gate refuses a release that loses more than this
    share of the keys matched in the current one.
  - `GARRULUS_DICTIONARY_DIR` (blank = off): directory of `dictionary-<xrKey>.bin`. `BUILD_DICTIONARY` builds the file
    of a new release there from `GARRULUS_XR_ZIP_URL` (default
    `https://download.checklistbank.org/col/xr_latest_coldp.zip`) and the in-process finder reloads it. With an empty
    directory the indexer builds the current release's dictionary at start (about 1.4 GB), and `FIND_NAMES` waits
    (30 minutes, no attempt) until it is ready. The build runs inside the indexer: check its `-Xmx` against the
    dictionary build's peak heap before the GBIF deploy. `GARRULUS_XR_ZIP_READ_TIMEOUT` (5m): a zip download silent
    that long is broken off and deferred as an outage.
  - `garrulus.finder.rollout-on-start` (true, property only): at start, a changed finder `configHash` enqueues
    `REPROCESS_NAMES {"all":true,"rollout":hash}`; the first start only records the baseline. After a dictionary
    bootstrap the finder was not ready at start, so restart once before changing the finder config (else that start
    becomes the baseline and the change is not rolled out). Two rollouts that overlap both run in full.
  - `GARRULUS_SNAPSHOT_BASE_URL` (`https://openalex.s3.amazonaws.com`): the free OpenAlex snapshot;
    `GARRULUS_SNAPSHOT_READ_TIMEOUT` (5m): a works file silent that long counts as broken off (the task fails and
    reads the file again).

## Identifier lookups, languages and salience

- `indexer` identifier lookups (M6c; `LINK_WORK`, `LINK_SOURCE`): `garrulus.links.enabled` (master) and
  `garrulus.links.<name>.enabled` (default true) for `crossref openalex europepmc biodiversitypmc zenodo-blr plazi
  wikidata ipni crossref-journal bhl-doi`. Behind the harvest switch: `GARRULUS_LINKS_SOURCE_CRON` (`0 45 1 2 * *`,
  `LINK_SOURCE` for every journal monthly) and `GARRULUS_LINKS_RETRY_CRON` (`0 15 6 * * *`, due misses: tasks of
  5000 ids, at most `GARRULUS_LINKS_RETRY_PER_DAY`, 100000, subjects per entity and day; the works budget left over
  goes to listed works no lookup has seen yet). A lookup whose service is
  down or whose daily cap is spent is skipped for the rest of the task: its targets get `next_try` = the retry time
  without counting a try (`link_attempt.attempts` 0) and the next lookup and page go on; only a task in which no lookup
  could ask anything is deferred. `garrulus.links.biodiversitypmc.max-requests-per-day` (200): Biodiversity PMC
  answers about 860 KB a document and cannot be asked for less, so that lookup applies only to works with acts or from
  a Plazi/BLR journal and counts its requests per UTC day in `api_usage` (`biodiversitypmc`); when the cap is spent its
  targets wait for 00:05 UTC. A batch whose answer passes the response cap (`garrulus.http.max-response-bytes`, 50 MB;
  one huge document) is asked again one id at a time, each request counted as sent even past the cap, and an id whose
  answer alone passes it is taken as found (WARN). Base URLs: `garrulus.links.{plazi,wikidata,ipni,biodiversitypmc}.base-url`.
- `indexer` languages (M6c, ADR-0010): `garrulus.language.{min-margin=0.10, min-title-words=3, min-text-letters=100,
  min-confidence=0.80, high-accuracy=false, title-margin=0.20}` (properties only). A title's detection decides alone
  only from `title-margin`; below it the detection agreeing with OpenAlex, then the abstract's, wins. An OpenAlex
  language the detector lacks (Uzbek) is kept unless the journal's known languages lack it, and only a clear English
  detection overrides it. Lingua's confidence is max-normalised, so the margin
  over the second language is the gate; `high-accuracy` costs about 1 GB of heap. The body, when read, decides first:
  a vote of its PARAGRAPH blocks by letters (up to 20,000), its FULLTEXT confidence the winner's share, used from
  `min-confidence`, so a translated summary at the top does not decide. A title is read with its found names masked
  (`FIND_NAMES`: the finder's TITLE mentions; `DETECT_LANGUAGE`: the stored ones). After a change, `DETECT_LANGUAGE
  {"all":true}`. Titles: `GARRULUS_TRANSLATION_ENABLED` (false), `GARRULUS_TRANSLATION_URL` (blank = off),
  `GARRULUS_TRANSLATION_MODEL` (`libretranslate-1.9.6/argos`), `GARRULUS_TRANSLATION_TIMEOUT` (30s); see
  CLAUDE.md "LibreTranslate".
- `indexer` salience (properties only, no env variables; set them in `application.yml`, `.env` or as `-D`/args):
  `garrulus.salience.{title=0.40, abstract=0.20, act=0.35, heading=0.15, share=0.25, repeat=0.15, ubiquity=0.50,
  ubiquity-full-share=0.02, threshold=0.35}`. A name with salience >= threshold is a main subject of the work.
- Genus guard (`GenusGuard`, `GARRULUS_SALIENCE_GENUS_GUARD`, `garrulus.salience.genus-guard`, default true): a genus
  that nothing in the work supports is never a main subject. Production showed lone genera that COL knows as main
  subjects: "Scopus" (the database), "Karnataka", "Tanzania", "Microbiota", "Bovine", "Sousa" (an author). Checked are
  names of kind UNINOMIAL whose parsed rank (`name_string.rank`) is GENUS. One of five supports, each outside REFERENCE
  blocks, keeps the flag: a mention with an act; a mention in italics or taxon markup (generator ITALIC or
  TAXON_MARKUP); a mention with the rank word beside it ("the genus Sousa", the finder's `rankWord` hint, stored as
  `"rankWord":true` in `mention.evidence`); a mention with a qualifier ("Gracilaria sp.", "Besnoitia spp.": any
  non-blank `mention.qualifier`, which the finder sets for "sp."/"spp." after a lone genus); a mention of another name
  that starts with the genus and a space (a species, "Carabus monilis" or "Carabus (Morphocarabus) monilis"). An
  abbreviation that was not expanded ("B. darlingi") does not count. The finder still finds and stores the name; only `main_subject` changes, and with it the
  work's codes and taxgroups (an unsupported genus adds neither). Salience is stored unchanged. Indexing, the XR
  re-placement and `RESCORE_SALIENCE` share `WorkIndexer.aggregate`, so all three apply it. A change of the switch, and
  the first deploy, reach the stored works with `RESCORE_SALIENCE {"all":true}`. The qualifier is a column of every
  stored mention, so that support works for stored works at once; mentions stored before the guard have no `rankWord`
  in their evidence, so that support counts only after a re-find (`REPROCESS_NAMES`). A known cost: a
  higher taxon stored as a genus-rank uninomial (production has "Homoptera", "Sauria", "Rhopalocera" that way) is
  checked like any genus and loses its main-subject flag unless something supports it; a production sample measures
  how often that happens. Curated dev measurement: `docs/judging.md`, "Genus guard (Task 11)".

## Index and lifecycle tasks

- Lifecycle task types (M5, ADR-0007):
  - `FIND_NAMES` also takes `"force":true` (run the finder again on the same document; a listed work goes to the pending
    index) and `"refetched":true` (set by a reprocess re-fetch: if the text is gone again, keep the names). `RESOLVE_CONTENT`
    also takes `"freeOnly":true` (skip paid routes) and `"reprocess":true` (no free full text, or a route that failed
    for good: keep the names, write nothing; a route that is down defers it 30 minutes).
  - `REPROCESS_NAMES` (`{"afterId":0,"batch":1000,"all":false,"force":true,"source":null,"workIds":null,"yearFrom":null,
    "yearTo":null,"rollout":null}`, batch at most 10000): forced `FIND_NAMES` at REPROCESS for works the finder has seen,
    continues per batch. Does nothing without a filter or `"all":true`; `force:false` enqueues plain `FIND_NAMES`, which
    does not name an already named document again but runs its `MATCH_NAMES` again (re-placed in the current release,
    `indexed_at` set; no `ARTICLE` for a follow that matched before).
  - `MATCH_PENDING` (`{"limit":n}`, default 1000, admin): enqueues `MATCH_NAMES` for listed works whose pending index has
    no QUEUED or RUNNING `MATCH_NAMES` (its task ended DEAD, or its enqueue was swallowed by a dedup key still held).
    `XR_FINISH` runs the same sweep (up to 100,000 works).
  - `XR_SWITCH` (`{"key":k,"refuse":false,"force":false}`; `auto` is set by `XR_CHECK`): starts PREPARING for release k.
    `refuse:true` also marks the old release REFUSED (rollback hold: no automatic switch back). `force:true` skips the
    gate. A refused key is cleared by an admin switch. Refused while another switch is running (also while the last
    one is SWITCHING).
  - `XR_PREMATCH` (`{"key","gen","afterName","afterHint","batch":2000}`) → `XR_GATE` (`{"key","gen"}`) → flip →
    `BUILD_DICTIONARY` (`{"key":k}`) and `XR_REPLACE` (`{"key","batch":500}`) → `XR_FINISH` (`{"key"}`). All steps are
    chained and idempotent; do not enqueue them by hand except to recover. Works that could not be placed (`skipped` in
    the payload and at the end in the release's note, an ERROR in the log) keep their old placement; the next switch or
    `REPROCESS_NAMES` places them. `XR_CANCEL` (`{"key","refuse":false}`) puts a
    PREPARING, PREPARED or gate/admin-refused release back to SEEN (or REFUSED); after the flip it is an ERROR no-op.
  - `BACKFILL` (`{"fromYear":2000,"toYear":<this year>,"files":null,"fromFile":0}`, all optional): reads the snapshot
    manifest, creates a run and one `BACKFILL_FILE` (`{"runId","idx","records"}`, never by hand) per file of the slice at
    priority `BACKFILL`. Imports articles and reviews of active FOLLOWED sources, `origin=BACKFILL`, and queues
    `RESOLVE_CONTENT`; an existing work (same OpenAlex id or DOI) is never changed. A repeated identical `BACKFILL` of a
    RUNNING run re-enqueues only the files not done (a DEAD file gets a new task); of a DONE run it starts a new run.
    A deploy (restart) during a backfill can use up attempts of the files being read; re-run the same `BACKFILL` to
    revive files that ended DEAD.
- `LINK_WORK` / `LINK_SOURCE` (M6c): `{"workId"}`/`{"sourceId"}`, `{"ids":[…]}` (at most 5000) or
  `{"afterId":0,"batch":…,"schemes":[…]}` (continues per batch). A `{"workId"}` task takes the next due ones of its
  priority with it, 100 works in all (`TaskQueue.absorb`: they end DONE, its own payload becomes `{"ids":[…]}`), because the
  lookups ask about 10 to 50 works a request. `LINK_WORK` is enqueued at `BACKGROUND` when a work is
  indexed the first time, except for works of origin `BACKFILL` (snapshot backfill, route backfills, the Crossref
  history, any layer's records older than the live window) and while no work lookup is on; the daily sweep catches
  those up (listed works without any `link_attempt` row, cursor `job_cursor` `link-untried:W`, within
  `retry-per-day`; a work no lookup applies to gets a marker row, lookup `none`). `LINK_SOURCE` after a journal's
  completion and monthly. A miss is asked again after 30 and 180 days, then never; the daily sweep queues the due ones
  (key `link-due:<W|S>:<day>:<page>`) unless those of an earlier day still wait. A batch the service refuses (one odd DOI) is
  asked again one by one and what is refused alone counts as a miss; a lookup that answers for none of its targets, or
  refuses us (401, 403), counts no try, the other lookups run, and the task fails with its error. `LINK_WORK {"afterId":0}` at
  `BACKGROUND` is an optional speed-up (after the M6c deploy or the full backfill); a new lookup back-fills with
  `{"afterId":0,"schemes":[…]}`.
- `TRANSLATE_TITLE` (M6c): `{"workId":n,"force":false}` or `{"all":true,"afterId":0,"batch":500,"force":false}` (non-Latin
  scripts first, continues per batch). Enqueued when a named work's language is not English and it has no English title;
  off (DONE, INFO) without the translation switch and URL. Stores a MACHINE `work_text` title, never `work.title`.
- `DETECT_LANGUAGE` (M6c, `{"afterId":0,"batch":1000,"all":false}` or `{"workIds":[…]}`, admin): detects the language from title,
  abstract and retained full text and decides again. By default only works whose `language_source` is null (legacy rows) or
  `UNDECIDED` are read; `"all":true` re-decides every work (after changing the detector or `garrulus.language.*`);
  `workIds` always decides the works named. `LanguageService.decide` is the only writer of `work.language`/`language_source`.
- Re-indexing: a work that is `INDEXED` stays `INDEXED` and listed while a new `FIND_NAMES` result waits in
  `mention_pending` / `classification_context_pending`; `MATCH_NAMES` swaps it in one transaction, without a gap.
  A re-index gives a follow an `ARTICLE` hit only if the follow did not match the previous index (ADR-0006,
  amendment), judged at the text level that index was built from (`work.names_text_level`) and placed in the
  current release; this holds for any `MATCH_NAMES` of a listed work, with or without a pending index. An XR switch never writes a hit. The first release-based match of a 5M-work index is a large CLB load.

```
# pin the XR (first key seen), then name and index every resolved work
curl ... -d '{"type":"XR_CHECK","payload":{},"priority":"LIVE","dedupKey":"xr-check:manual"}'
curl ... -d '{"type":"FIND_PENDING","payload":{"limit":100000},"priority":"REPROCESS","dedupKey":"find-pending:manual"}'
```

```
# M5 by hand (18080, $ADMIN_TOKEN as above)
# switch to a release by key (also back to an older one); add "refuse":true to hold the old release, "force":true to skip the gate
curl ... -d '{"type":"XR_SWITCH","payload":{"key":315557},"priority":"REPROCESS","dedupKey":"xr-switch:manual"}'
# cancel before the flip, optionally refusing the key
curl ... -d '{"type":"XR_CANCEL","payload":{"key":315557,"refuse":false},"priority":"LIVE","dedupKey":"xr-cancel:manual"}'
# reprocess one journal's works with the current finder (source = source.id), then everything
curl ... -d '{"type":"REPROCESS_NAMES","payload":{"source":42,"batch":500},"priority":"REPROCESS","dedupKey":"reprocess:manual:src42"}'
curl ... -d '{"type":"REPROCESS_NAMES","payload":{"all":true},"priority":"REPROCESS","dedupKey":"reprocess:manual:all"}'
# backfill a slice: 3 snapshot files from file 10, years 2020 to 2024 (omit for 2000 to now, all files)
curl ... -d '{"type":"BACKFILL","payload":{"fromYear":2020,"toYear":2024,"files":3,"fromFile":10},"priority":"BACKFILL","dedupKey":"backfill:manual"}'
```
